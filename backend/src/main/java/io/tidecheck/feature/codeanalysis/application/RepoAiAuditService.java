package io.tidecheck.feature.codeanalysis.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Sort;
import io.tidecheck.ai.AiNotConfiguredException;
import io.tidecheck.ai.UpstreamAiClient;
import io.tidecheck.ai.dto.ChatCompletionRequest;
import io.tidecheck.ai.dto.ChatCompletionResponse;
import io.tidecheck.ai.dto.ChatCompletionUsage;
import io.tidecheck.ai.dto.ChatMessage;
import io.tidecheck.domain.CodeAnalysisFinding;
import io.tidecheck.domain.CodeAnalysisJob;
import io.tidecheck.domain.CodeRepository;
import io.tidecheck.domain.CodeRule;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.feature.codeanalysis.application.RepoContextPacker.LinkedImageContext;
import io.tidecheck.feature.codeanalysis.application.RepoContextPacker.SemgrepFindingSummary;
import io.tidecheck.feature.codeanalysis.domain.CodeRepositoryNotFoundException;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditDeltaEvent;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditDoneEvent;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditErrorEvent;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditFocus;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditPhase;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditRequest;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditStatusEvent;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditStreamEvent;
import io.tidecheck.feature.codeanalysis.domain.RepoAuditUsage;
import io.tidecheck.feature.codeanalysis.domain.RepoContextBundle;
import io.tidecheck.feature.codeanalysis.domain.RepoContextMeta;
import io.tidecheck.feature.codeanalysis.ports.out.Checkout;
import io.tidecheck.feature.codeanalysis.ports.out.SourceCheckoutPort;
import io.tidecheck.feature.scanning.application.ImageInventory;
import io.tidecheck.feature.settings.application.SettingsService;
import io.tidecheck.feature.settings.domain.AiProviderMode;
import io.tidecheck.feature.settings.domain.AiProviderSettingsView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.jbosslog.JBossLog;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Orchestrates single-request whole-repository long-context AI audits without chunking or RAG.
 * Reads repository metadata and decrypted credentials inside a short transaction, performs the
 * checkout in a bounded try-with-resources block, and closes the checkout before streaming to the
 * configured OpenAI-compatible provider.
 */
@JBossLog
@ApplicationScoped
public class RepoAiAuditService {

    static final int MAX_CUSTOM_INSTRUCTIONS_CHARS = 2000;
    private static final int MIN_OVERRIDE_CHARS = 10_000;

    interface AuditDataLookup {
        AuditSnapshot loadSnapshot(UUID codeRepositoryId, UUID imageId);
    }

    record AuditSnapshot(
            String repositoryName,
            String gitUrl,
            String branch,
            String credential,
            List<SemgrepFindingSummary> semgrepFindings,
            LinkedImageContext linkedImage) {
    }

    private final SourceCheckoutPort checkout;
    private final SettingsService settingsService;
    private final UpstreamAiClient upstreamAiClient;
    private final ObjectMapper objectMapper;
    private final int maxAuditChars;
    private final AuditDataLookup dataLookup;

    @Inject
    public RepoAiAuditService(
            SourceCheckoutPort checkout,
            CodeRepositoryService codeRepositoryService,
            SettingsService settingsService,
            UpstreamAiClient upstreamAiClient,
            ObjectMapper objectMapper,
            @ConfigProperty(name = "tidecheck.ai.audit-max-chars", defaultValue = "12000000")
                    int maxAuditChars) {
        this(
                checkout,
                settingsService,
                upstreamAiClient,
                objectMapper,
                maxAuditChars,
                new PanacheAuditDataLookup(codeRepositoryService, objectMapper));
    }

    RepoAiAuditService(
            SourceCheckoutPort checkout,
            SettingsService settingsService,
            UpstreamAiClient upstreamAiClient,
            ObjectMapper objectMapper,
            int maxAuditChars,
            AuditDataLookup dataLookup) {
        this.checkout = Objects.requireNonNull(checkout, "checkout must not be null");
        this.settingsService = Objects.requireNonNull(settingsService, "settingsService must not be null");
        this.upstreamAiClient = Objects.requireNonNull(upstreamAiClient, "upstreamAiClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.maxAuditChars = maxAuditChars <= 0 ? RepoContextPacker.DEFAULT_MAX_CHARS : maxAuditChars;
        this.dataLookup = Objects.requireNonNull(dataLookup, "dataLookup must not be null");
    }

    public RepoContextBundle buildRepositoryBundle(
            UUID codeRepositoryId, UUID imageId, Integer maxCharsOverride) {
        if (codeRepositoryId == null) {
            throw new IllegalArgumentException("codeRepositoryId is required");
        }
        AuditSnapshot snapshot = dataLookup.loadSnapshot(codeRepositoryId, imageId);
        int effectiveMaxChars = resolveEffectiveMaxChars(maxCharsOverride);
        try (Checkout source = checkout.checkout(snapshot.gitUrl(), snapshot.branch(), snapshot.credential())) {
            return RepoContextPacker.pack(
                    source.directory(),
                    snapshot.repositoryName(),
                    snapshot.branch(),
                    source.commit(),
                    snapshot.semgrepFindings(),
                    snapshot.linkedImage(),
                    effectiveMaxChars);
        }
    }

    public StreamingOutput prepareAudit(UUID codeRepositoryId, RepoAuditRequest request) {
        if (codeRepositoryId == null) {
            throw new IllegalArgumentException("codeRepositoryId is required");
        }
        RepoAuditFocus focus = RepoAuditFocus.fromWire(request == null ? null : request.focus());
        String customInstructions = normalizeCustomInstructions(
                request == null ? null : request.customInstructions());

        AiProviderSettingsView ai = settingsService.ai();
        if (ai == null
                || ai.mode() != AiProviderMode.OPENAI_COMPATIBLE
                || ai.endpoint() == null
                || ai.endpoint().isBlank()
                || ai.modelId() == null
                || ai.modelId().isBlank()) {
            throw new AiNotConfiguredException();
        }

        AuditSnapshot snapshot = dataLookup.loadSnapshot(
                codeRepositoryId, request == null ? null : request.imageId());
        String apiKey = settingsService.apiKey();

        return out -> streamAudit(out, ai, apiKey, snapshot, focus, customInstructions);
    }

    private void streamAudit(
            OutputStream out,
            AiProviderSettingsView ai,
            String apiKey,
            AuditSnapshot snapshot,
            RepoAuditFocus focus,
            String customInstructions) {
        try {
            writeEvent(out, new RepoAuditStatusEvent(RepoAuditPhase.CHECKOUT));

            RepoContextBundle bundle;
            try (Checkout source = checkout.checkout(
                    snapshot.gitUrl(), snapshot.branch(), snapshot.credential())) {
                bundle = RepoContextPacker.pack(
                        source.directory(),
                        snapshot.repositoryName(),
                        snapshot.branch(),
                        source.commit(),
                        snapshot.semgrepFindings(),
                        snapshot.linkedImage(),
                        maxAuditChars);
            }

            RepoContextMeta meta = RepoContextMeta.fromBundle(bundle, ai.modelId(), focus);
            writeEvent(out, meta);
            writeEvent(out, new RepoAuditStatusEvent(RepoAuditPhase.STREAMING));

            String payloadJson = buildCompletionPayload(
                    ai.modelId(),
                    systemPromptFor(focus, customInstructions),
                    bundle.promptContent());
            InputStream upstreamStream = upstreamAiClient.streamChatCompletion(
                    ai.endpoint(), apiKey, payloadJson);
            RepoAuditUsage usage = forwardUpstreamDeltas(upstreamStream, out);

            writeEvent(out, new RepoAuditDoneEvent(usage));
        } catch (RuntimeException | IOException exception) {
            log.warnf("Whole-repo AI audit failed for repository %s: %s",
                    snapshot.repositoryName(), exception.getClass().getSimpleName());
            try {
                writeEvent(out, new RepoAuditErrorEvent(safeErrorMessage(exception)));
            } catch (IOException ignored) {
                // Client disconnected while reporting stream failure.
            }
        }
    }

    private RepoAuditUsage forwardUpstreamDeltas(InputStream upstreamStream, OutputStream out)
            throws IOException {
        boolean seenSse = false;
        StringBuilder nonSseBody = null;
        RepoAuditUsage lastUsage = null;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(upstreamStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!seenSse && nonSseBody == null) {
                    if (line.isBlank()) {
                        continue;
                    }
                    if (isSseLine(line)) {
                        seenSse = true;
                    } else {
                        nonSseBody = new StringBuilder(line).append('\n');
                        continue;
                    }
                }

                if (seenSse) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if (data.isEmpty() || "[DONE]".equals(data)) {
                        continue;
                    }
                    RepoAuditUsage usage = emitDeltasFromJsonChunk(data, out, false);
                    if (usage != null) {
                        lastUsage = usage;
                    }
                } else {
                    nonSseBody.append(line).append('\n');
                }
            }
        }

        if (!seenSse && nonSseBody != null && !nonSseBody.isEmpty()) {
            RepoAuditUsage usage = emitDeltasFromJsonChunk(nonSseBody.toString(), out, true);
            if (usage != null) {
                lastUsage = usage;
            }
        }
        return lastUsage;
    }

    private RepoAuditUsage emitDeltasFromJsonChunk(
            String json, OutputStream out, boolean allowMessageFallback) throws IOException {
        ChatCompletionResponse root;
        try {
            root = objectMapper.readValue(json, ChatCompletionResponse.class);
        } catch (JsonProcessingException ignored) {
            return null;
        }
        if (root == null) {
            return null;
        }
        String deltaText = root.firstDeltaContent();
        if (deltaText != null && !deltaText.isEmpty()) {
            writeEvent(out, new RepoAuditDeltaEvent(deltaText));
        } else if (allowMessageFallback) {
            String messageText = root.firstMessageContent();
            if (messageText != null && !messageText.isEmpty()) {
                writeEvent(out, new RepoAuditDeltaEvent(messageText));
            }
        }
        ChatCompletionUsage usage = root.usage();
        return usage == null
                ? null
                : new RepoAuditUsage(
                        usage.promptTokens(), usage.completionTokens(), usage.totalTokens());
    }

    private static boolean isSseLine(String line) {
        return line.startsWith("data:")
                || line.startsWith("event:")
                || line.startsWith("id:")
                || line.startsWith("retry:")
                || line.startsWith(":");
    }

    private void writeEvent(OutputStream out, RepoAuditStreamEvent event) throws IOException {
        String json = objectMapper.writeValueAsString(event);
        String frame = "event: " + event.eventName() + "\ndata: " + json + "\n\n";
        out.write(frame.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private String buildCompletionPayload(String modelId, String systemPrompt, String userPrompt) {
        ChatCompletionRequest payload = new ChatCompletionRequest(
                modelId,
                true,
                List.of(
                        new ChatMessage("system", systemPrompt),
                        new ChatMessage("user", userPrompt)));
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize whole-repo audit prompt", exception);
        }
    }

    private int resolveEffectiveMaxChars(Integer override) {
        if (override == null) {
            return maxAuditChars;
        }
        return Math.max(MIN_OVERRIDE_CHARS, Math.min(maxAuditChars, override));
    }

    private static String normalizeCustomInstructions(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_CUSTOM_INSTRUCTIONS_CHARS) {
            throw new IllegalArgumentException(
                    "customInstructions must be at most " + MAX_CUSTOM_INSTRUCTIONS_CHARS + " characters");
        }
        return trimmed;
    }

    static String systemPromptFor(RepoAuditFocus focus, String customInstructions) {
        String base = """
                You are a principal application security engineer auditing an entire source code repository
                provided in a single request (no chunking, no RAG). Ground every observation strictly in the
                supplied source files, Semgrep findings, and optional linked container image SBOM/CVEs.
                Cite exact file paths and line numbers (`path:line`). Never invent symbols, files, or CVEs
                that are not present in the context. Write clear Markdown.""";
        String focusDirective = switch (focus) {
            case SECURITY_AUDIT -> """
                    Focus on repository-scale, cross-file security risks that single-file scanners miss:
                    1. Cross-module taint flows, missing validation, or unsafe sink usage across callers.
                    2. Triage and reachability verification for the listed Semgrep findings and any linked container CVEs (identify likely false positives vs. reachable exposures).
                    3. Architectural security posture gaps (secrets handling, process execution, SSRF, SQL/file bounds) with prioritized remediation.""";
            case AUTH_FLOWS -> """
                    Focus on end-to-end authentication, session, authorization, and access-control boundaries:
                    1. Trace every entry point (REST endpoints, MCP tools, filters, frontend route guards/clients) to verify authN/authZ enforcement.
                    2. Identify unguarded or inconsistently protected endpoints, scope/role mismatches, CSRF/CORS/origin gaps, and token or credential handling flaws.
                    3. Provide an entry-point security matrix citing exact `path:line` handlers.""";
            case REMEDIATION_PATCHES -> """
                    Focus on producing actionable, repository-consistent code fixes:
                    1. Prioritize the highest-impact vulnerabilities across the codebase, Semgrep findings, and linked container CVEs.
                    2. Provide concrete unified `diff` patches that follow the repository's existing architecture, types, and error-handling conventions.
                    3. Include targeted verification test cases for each proposed patch.""";
        };
        if (customInstructions == null || customInstructions.isBlank()) {
            return base + "\n\n" + focusDirective;
        }
        return base + "\n\n" + focusDirective + "\n\nAdditional operator instructions:\n" + customInstructions;
    }

    private static String safeErrorMessage(Exception exception) {
        if (exception instanceof UpstreamAiClient.UpstreamException) {
            return "AI provider request failed";
        }
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return "Whole-repo audit failed";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    @RequiredArgsConstructor
    private static final class PanacheAuditDataLookup implements AuditDataLookup {

        private final CodeRepositoryService codeRepositoryService;
        private final ObjectMapper objectMapper;

        @Override
        public AuditSnapshot loadSnapshot(UUID codeRepositoryId, UUID imageId) {
            return QuarkusTransaction.requiringNew().call(() -> {
                CodeRepository repository = CodeRepository.findById(codeRepositoryId);
                if (repository == null) {
                    throw new CodeRepositoryNotFoundException(
                            "Code repository not found: " + codeRepositoryId);
                }
                String url = CodeRepositoryService.validateGitUrl(repository.gitUrl);
                String branch = repository.branch == null || repository.branch.isBlank()
                        ? "main"
                        : repository.branch.trim();
                CodeRepositoryService.validateBranch(branch);
                String credential = codeRepositoryService.decryptedCredential(repository);

                List<SemgrepFindingSummary> semgrepFindings = loadSemgrepFindings(codeRepositoryId);
                LinkedImageContext linkedImage = imageId == null ? null : loadLinkedImage(imageId);

                return new AuditSnapshot(
                        repository.name,
                        url,
                        branch,
                        credential,
                        semgrepFindings,
                        linkedImage);
            });
        }

        private List<SemgrepFindingSummary> loadSemgrepFindings(UUID codeRepositoryId) {
            CodeAnalysisJob latestCompleted = CodeAnalysisJob.find(
                            "codeRepositoryId = ?1 and status = ?2 order by createdAt desc, id desc",
                            codeRepositoryId,
                            CodeAnalysisJob.Status.COMPLETED)
                    .firstResult();
            if (latestCompleted == null) {
                return List.of();
            }
            List<CodeAnalysisFinding> findings = CodeAnalysisFinding.find(
                    "jobId = ?1 order by startLine, id", latestCompleted.id).list();
            if (findings.isEmpty()) {
                return List.of();
            }
            Map<String, String> ruleMessages = new HashMap<>();
            List<SemgrepFindingSummary> summaries = new ArrayList<>(findings.size());
            for (CodeAnalysisFinding finding : findings) {
                String message = "";
                if (finding.ruleId != null) {
                    message = ruleMessages.computeIfAbsent(finding.ruleId, ruleId -> {
                        CodeRule rule = CodeRule.findById(ruleId);
                        return rule == null || rule.message == null ? "" : rule.message;
                    });
                }
                summaries.add(new SemgrepFindingSummary(
                        finding.ruleId,
                        finding.severity,
                        finding.filePath,
                        finding.startLine == null ? 0 : finding.startLine,
                        finding.endLine == null ? 0 : finding.endLine,
                        message));
            }
            return List.copyOf(summaries);
        }

        private LinkedImageContext loadLinkedImage(UUID imageId) {
            Image image = Image.findById(imageId);
            if (image == null || image.status != Image.Status.ACTIVE) {
                throw new CodeRepositoryNotFoundException("Container image not found: " + imageId);
            }
            List<ScanJob> jobs = ScanJob
                    .find("imageId", Sort.by("id").descending(), imageId)
                    .list();
            ImageInventory inventory = ImageInventory.of(imageId, image.reference, jobs, objectMapper);
            List<String> packages = inventory.available()
                    ? inventory.packages().stream()
                            .map(pkg -> {
                                String ver = pkg.version() == null || pkg.version().isBlank()
                                        ? ""
                                        : "@" + pkg.version();
                                String type = pkg.type() == null || pkg.type().isBlank()
                                        ? ""
                                        : " (" + pkg.type() + ")";
                                return pkg.name() + ver + type;
                            })
                            .toList()
                    : List.of();

            List<String> cveLines = new ArrayList<>();
            ScanJob latestCompleted = jobs.stream()
                    .filter(job -> job.status == ScanJob.Status.COMPLETED)
                    .findFirst()
                    .orElse(null);
            if (latestCompleted != null) {
                List<Finding> findings = Finding.find(
                        "scanJobId = ?1 and ignored = false order by id", latestCompleted.id).list();
                for (Finding finding : findings) {
                    String ver = finding.version == null || finding.version.isBlank()
                            ? ""
                            : "@" + finding.version;
                    String fix = finding.fixedVersion == null || finding.fixedVersion.isBlank()
                            ? ""
                            : " (fix: " + finding.fixedVersion + ")";
                    cveLines.add("[" + finding.severity + "] " + finding.vulnId
                            + " in " + finding.component + ver + fix
                            + " via " + finding.scanner);
                }
            }
            return new LinkedImageContext(image.reference, packages, List.copyOf(cveLines));
        }
    }
}

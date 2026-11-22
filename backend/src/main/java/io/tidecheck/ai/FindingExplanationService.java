package io.tidecheck.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.domain.Finding;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import io.tidecheck.settings.AiProviderMode;
import io.tidecheck.settings.SettingsService;
import io.tidecheck.settings.SettingsService.AiProviderSettingsView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.StreamingOutput;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds server-owned explanations for stored findings and streams plain-text deltas.
 * Never mutates findings, scan jobs, or persisted state.
 */
@ApplicationScoped
public class FindingExplanationService {

    static final String SYSTEM_PROMPT = """
            You are a container security analyst. Explain one finding from a scanner report.
            Use ONLY the supplied fields. Do not invent CVSS scores, exploit availability, or advisory text.
            If the scanner detail is insufficient, say what is missing. Structure: what it is, why it matters,
            how it is exploited in practice (general terms), and the concrete remediation for this image.
            Keep it under 250 words. Plain text, no markdown headings.""";

    public static final class FindingNotFoundException extends RuntimeException {
        public FindingNotFoundException() {
            super("finding not found");
        }
    }

    public static final class AiNotConfiguredException extends RuntimeException {
        public AiNotConfiguredException() {
            super("ai provider is not configured");
        }
    }

    record FindingContext(
            Finding finding,
            String imageReference,
            String imageArchitecture) {
    }

    interface FindingLookup {
        Optional<FindingContext> findByFindingId(Long findingId);
    }

    private final SettingsService settingsService;
    private final UpstreamAiClient upstreamAiClient;
    private final ObjectMapper objectMapper;
    private final FindingLookup findingLookup;

    @Inject
    public FindingExplanationService(
            SettingsService settingsService,
            UpstreamAiClient upstreamAiClient,
            ObjectMapper objectMapper) {
        this(settingsService, upstreamAiClient, objectMapper, new PanacheFindingLookup());
    }

    FindingExplanationService(
            SettingsService settingsService,
            UpstreamAiClient upstreamAiClient,
            ObjectMapper objectMapper,
            FindingLookup findingLookup) {
        this.settingsService = Objects.requireNonNull(settingsService, "settingsService must not be null");
        this.upstreamAiClient = Objects.requireNonNull(upstreamAiClient, "upstreamAiClient must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.findingLookup = Objects.requireNonNull(findingLookup, "findingLookup must not be null");
    }

    public StreamingOutput prepareExplanation(Long findingId) {
        FindingContext context = findingLookup.findByFindingId(findingId)
                .orElseThrow(FindingNotFoundException::new);

        AiProviderSettingsView ai = settingsService.ai();
        if (ai.mode() == AiProviderMode.NONE) {
            throw new AiNotConfiguredException();
        }

        if (ai.mode() == AiProviderMode.BUILTIN) {
            String builtinText = buildBuiltinExplanation(context);
            return out -> {
                out.write(builtinText.getBytes(StandardCharsets.UTF_8));
                out.flush();
            };
        }

        if (ai.endpoint() == null || ai.endpoint().isBlank()
                || ai.modelId() == null || ai.modelId().isBlank()) {
            throw new AiNotConfiguredException();
        }

        String userPrompt = buildUserPrompt(context);
        String requestJson = buildCompletionPayload(ai.modelId(), userPrompt);
        InputStream upstreamStream = upstreamAiClient.streamChatCompletion(
                ai.endpoint(), settingsService.apiKey(), requestJson);

        return out -> streamAssistantDeltas(upstreamStream, out);
    }

    static String buildUserPrompt(FindingContext context) {
        Finding finding = context.finding();
        String imageRef = nonBlankOrDefault(context.imageReference(), "unknown");
        String arch = nonBlankOrDefault(context.imageArchitecture(), "unknown");
        String scanner = nonBlankOrDefault(finding.scanner, "unknown");
        String vulnId = nonBlankOrDefault(finding.vulnId, "unknown");
        String component = nonBlankOrDefault(finding.component, "unknown");
        if (finding.version != null && !finding.version.isBlank()) {
            component = component + "@" + finding.version.trim();
        }
        String severity = finding.severity == null ? "UNKNOWN" : finding.severity.name();
        String status = finding.status == null ? "OPEN" : finding.status.name();
        String detail = finding.detail == null || finding.detail.isBlank()
                ? "detail unavailable"
                : finding.detail.trim();

        return "image=" + imageRef + " (" + arch + "); "
                + "scanner=" + scanner + "; "
                + "vulnId=" + vulnId + "; "
                + "component=" + component + "; "
                + "severity=" + severity + "; "
                + "status=" + status + "; "
                + "detail=" + detail;
    }

    private String buildCompletionPayload(String modelId, String userPrompt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", modelId);
        payload.put("stream", true);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content", userPrompt)));
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize explanation prompt", exception);
        }
    }

    private void streamAssistantDeltas(InputStream upstreamStream, OutputStream out) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(upstreamStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data:")) {
                    continue;
                }
                String payload = line.substring(5).trim();
                if (payload.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(payload)) {
                    break;
                }
                String delta = extractDelta(payload);
                if (delta != null && !delta.isEmpty()) {
                    out.write(delta.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            }
        }
    }

    private String extractDelta(String jsonPayload) {
        try {
            JsonNode root = objectMapper.readTree(jsonPayload);
            JsonNode firstChoice = root.path("choices").path(0);
            JsonNode deltaContent = firstChoice.path("delta").get("content");
            if (deltaContent != null && deltaContent.isTextual()) {
                return deltaContent.asText();
            }
            JsonNode messageContent = firstChoice.path("message").get("content");
            if (messageContent != null && messageContent.isTextual()) {
                return messageContent.asText();
            }
            return null;
        } catch (JsonProcessingException ignored) {
            return null;
        }
    }

    private static String buildBuiltinExplanation(FindingContext context) {
        Finding finding = context.finding();
        String imageRef = nonBlankOrDefault(context.imageReference(), "this image");
        String arch = nonBlankOrDefault(context.imageArchitecture(), "unknown architecture");
        String component = nonBlankOrDefault(finding.component, "the reported component");
        if (finding.version != null && !finding.version.isBlank()) {
            component = component + "@" + finding.version.trim();
        }
        String severity = finding.severity == null ? "UNKNOWN" : finding.severity.name();
        String status = finding.status == null ? "OPEN" : finding.status.name();
        String detailSummary = finding.detail == null || finding.detail.isBlank()
                ? "Scanner detail is unavailable; missing package fix version or advisory summary prevents confirming exact patch bounds."
                : "Scanner detail: " + finding.detail.trim();

        return "What it is: " + nonBlankOrDefault(finding.scanner, "The scanner")
                + " reported " + nonBlankOrDefault(finding.vulnId, "a finding")
                + " in " + component + " on " + imageRef + " (" + arch + ") with "
                + severity + " severity (status " + status + ").\n\n"
                + "Why it matters: " + detailSummary + "\n\n"
                + "How it is exploited in practice: When a container exposes or executes an affected package or library, "
                + "untrusted inputs or runtime processes reaching that component can trigger the flaw depending on container privileges and exposure.\n\n"
                + "Concrete remediation: Rebuild " + imageRef + " from an updated base image or upgrade "
                + component + " to a patched release, then re-run the scan to verify the finding resolves.";
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static final class PanacheFindingLookup implements FindingLookup {
        @Override
        public Optional<FindingContext> findByFindingId(Long findingId) {
            if (findingId == null) {
                return Optional.empty();
            }
            Finding finding = Finding.findById(findingId);
            if (finding == null) {
                return Optional.empty();
            }
            ScanJob job = finding.scanJobId == null ? null : ScanJob.findById(finding.scanJobId);
            Image image = (job == null || job.imageId == null) ? null : Image.findById(job.imageId);
            String ref = image == null ? null : image.reference;
            String arch = image == null ? null : image.architecture;
            return Optional.of(new FindingContext(finding, ref, arch));
        }
    }
}

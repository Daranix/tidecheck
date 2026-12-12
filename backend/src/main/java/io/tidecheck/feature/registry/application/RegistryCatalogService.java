package io.tidecheck.feature.registry.application;

import io.tidecheck.feature.registry.domain.CatalogResult;
import io.tidecheck.feature.registry.domain.TagsResult;
import io.tidecheck.feature.registry.ports.out.RegistryHttpPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.tidecheck.crypto.CredentialCipher;
import io.tidecheck.domain.ContainerRegistry;
import io.tidecheck.feature.image.domain.ImageReference;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discovers container image references from a configured {@link ContainerRegistry}.
 * Supports OCI Distribution v2 ({@code /v2/_catalog} + {@code /v2/<repo>/tags/list})
 * as well as Docker Hub, GHCR, and GitLab REST APIs.
 */
@ApplicationScoped
public class RegistryCatalogService {

    private static final int MAX_REPOS = 50;
    private static final int MAX_TAGS_PER_REPO = 20;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern BEARER_PARAM = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    private final CredentialCipher cipher;
    private final ObjectMapper mapper;
    private final RegistryHttpPort http;

    @Inject
    public RegistryCatalogService(CredentialCipher cipher, ObjectMapper mapper, RegistryHttpPort http) {
        this.cipher = cipher;
        this.mapper = mapper;
        this.http = http;
    }

    public CatalogResult discover(ContainerRegistry registry) {
        String credential = decryptCredential(registry);
        try {
            return switch (registry.registryType) {
                case DOCKER_HUB -> discoverDockerHub(registry.url, credential);
                case GHCR -> discoverGhcr(registry.url, credential);
                case GITLAB -> discoverGitLab(registry.url, credential);
                default -> discoverOciV2(registry.url, credential);
            };
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CatalogResult(List.of(), "Catalog discovery interrupted");
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new CatalogResult(List.of(), "Unable to query registry: " + msg);
        }
    }

    public TagsResult listTags(ContainerRegistry registry, String image) {
        if (registry == null || image == null || image.isBlank()) {
            return new TagsResult(List.of(), false);
        }
        String credential = decryptCredential(registry);
        ImageReference reference = ImageReference.parse(image.trim());
        String repoPath = reference.repository();
        String host;
        if (reference.host() != null) {
            host = reference.host();
        } else {
            URI base = normalizeBaseUri(registry.url);
            host = base.getAuthority().toLowerCase(Locale.ROOT);
        }
        if (repoPath.isBlank()) {
            return new TagsResult(List.of(), false);
        }
        try {
            String scheme = registry.url != null && registry.url.startsWith("http://") ? "http" : "https";
            HttpResponse<String> res = sendWithOciAuth(
                    scheme + "://" + host + "/v2/" + repoPath + "/tags/list?n=" + MAX_TAGS_PER_REPO,
                    credential);
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                return new TagsResult(List.of(), false);
            }
            JsonNode tagsNode = mapper.readTree(res.body()).path("tags");
            if (!tagsNode.isArray()) {
                return new TagsResult(List.of(), false);
            }
            List<String> tags = new ArrayList<>();
            for (JsonNode tag : tagsNode) {
                String value = tag.asText();
                if (!value.isBlank()) {
                    tags.add(value);
                }
            }
            return new TagsResult(tags, tags.size() >= MAX_TAGS_PER_REPO);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new TagsResult(List.of(), false);
        } catch (IOException exception) {
            return new TagsResult(List.of(), false);
        }
    }

    private CatalogResult discoverOciV2(String rawUrl, String credential)
            throws IOException, InterruptedException {
        URI base = normalizeBaseUri(rawUrl);
        String host = base.getPort() > 0 ? base.getHost() + ":" + base.getPort() : base.getHost();
        String basePath = base.toString().replaceAll("/+$", "");

        HttpResponse<String> catalogRes = sendWithOciAuth(basePath + "/v2/_catalog?n=" + MAX_REPOS, credential);
        if (catalogRes.statusCode() == 401 || catalogRes.statusCode() == 403) {
            return new CatalogResult(List.of(), "Registry authentication failed (HTTP " + catalogRes.statusCode() + ")");
        }
        if (catalogRes.statusCode() == 404 || catalogRes.statusCode() == 405) {
            return new CatalogResult(List.of(), "This registry does not expose /v2/_catalog");
        }
        if (catalogRes.statusCode() < 200 || catalogRes.statusCode() >= 300) {
            return new CatalogResult(List.of(), "Registry returned HTTP " + catalogRes.statusCode());
        }

        JsonNode root = mapper.readTree(catalogRes.body());
        JsonNode reposNode = root.path("repositories");
        if (!reposNode.isArray() || reposNode.isEmpty()) {
            return new CatalogResult(List.of(), "No repositories found in catalog");
        }

        List<String> discovered = new ArrayList<>();
        boolean truncated = reposNode.size() >= MAX_REPOS;
        int repoCount = 0;
        for (JsonNode repoNode : reposNode) {
            if (repoCount++ >= MAX_REPOS) {
                truncated = true;
                break;
            }
            String repo = repoNode.asText();
            HttpResponse<String> tagsRes = sendWithOciAuth(
                    basePath + "/v2/" + repo + "/tags/list?n=" + MAX_TAGS_PER_REPO, credential);
            if (tagsRes.statusCode() >= 200 && tagsRes.statusCode() < 300) {
                JsonNode tags = mapper.readTree(tagsRes.body()).path("tags");
                if (tags.isArray()) {
                    if (tags.size() >= MAX_TAGS_PER_REPO) {
                        truncated = true;
                    }
                    int tagCount = 0;
                    for (JsonNode tag : tags) {
                        if (tagCount++ >= MAX_TAGS_PER_REPO) break;
                        discovered.add(host + "/" + repo + ":" + tag.asText());
                    }
                }
            }
        }
        return new CatalogResult(discovered, "Discovered " + discovered.size() + " image(s)", truncated);
    }

    private CatalogResult discoverDockerHub(String rawUrl, String credential)
            throws IOException, InterruptedException {
        URI uri = normalizeBaseUri(rawUrl);
        String path = uri.getPath().replaceAll("^/+|/+$", "");
        String namespace = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        if (namespace.isBlank()) {
            return new CatalogResult(List.of(),
                    "Specify a Docker Hub namespace in the URL (e.g. https://hub.docker.com/u/myorg)");
        }

        String listUrl = "https://hub.docker.com/v2/repositories/"
                + URLEncoder.encode(namespace, StandardCharsets.UTF_8) + "?page_size=25";
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(listUrl)).timeout(TIMEOUT).GET();
        applyCredentialHeader(req, credential, false);
        HttpResponse<String> res = http.send(req.build());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            return new CatalogResult(List.of(), "Docker Hub returned HTTP " + res.statusCode());
        }

        JsonNode results = mapper.readTree(res.body()).path("results");
        List<String> discovered = new ArrayList<>();
        boolean truncated = results.size() >= 25;
        for (JsonNode repo : results) {
            String name = repo.path("name").asText();
            String tagsUrl = "https://hub.docker.com/v2/repositories/"
                    + URLEncoder.encode(namespace, StandardCharsets.UTF_8) + "/"
                    + URLEncoder.encode(name, StandardCharsets.UTF_8) + "/tags?page_size=10";
            HttpRequest.Builder tagReq = HttpRequest.newBuilder(URI.create(tagsUrl)).timeout(TIMEOUT).GET();
            applyCredentialHeader(tagReq, credential, false);
            HttpResponse<String> tagRes = http.send(tagReq.build());
            if (tagRes.statusCode() >= 200 && tagRes.statusCode() < 300) {
                JsonNode tagResults = mapper.readTree(tagRes.body()).path("results");
                if (tagResults.size() >= 10) {
                    truncated = true;
                }
                for (JsonNode tag : tagResults) {
                    discovered.add(namespace + "/" + name + ":" + tag.path("name").asText());
                }
            }
        }
        return new CatalogResult(discovered, "Discovered " + discovered.size() + " image(s)", truncated);
    }

    private CatalogResult discoverGhcr(String rawUrl, String credential)
            throws IOException, InterruptedException {
        URI uri = normalizeBaseUri(rawUrl);
        String path = uri.getPath() == null ? "" : uri.getPath().replaceAll("^/+|/+$", "");
        String credUser = credential != null && credential.contains(":")
                ? credential.substring(0, credential.indexOf(':')).trim()
                : "";

        if (path.contains("/")) {
            List<String> tags = listGhcrTags(path, credential);
            List<String> discovered = new ArrayList<>();
            if (tags.isEmpty()) {
                discovered.add("ghcr.io/" + path);
            } else {
                for (String tag : tags) {
                    discovered.add("ghcr.io/" + path + ":" + tag);
                }
            }
            return new CatalogResult(
                    discovered, "Discovered " + discovered.size() + " image(s)", tags.size() >= 10);
        }

        if (credential == null || credential.isBlank()) {
            return new CatalogResult(List.of(), "GHCR catalog discovery requires a GitHub token");
        }

        String owner = !path.isBlank() ? path : credUser;
        List<String> candidates = new ArrayList<>();
        candidates.add("https://api.github.com/user/packages?package_type=container&per_page=100");
        if (!owner.isBlank()) {
            String encodedOwner = URLEncoder.encode(owner, StandardCharsets.UTF_8);
            candidates.add("https://api.github.com/users/" + encodedOwner + "/packages?package_type=container&per_page=100");
            candidates.add("https://api.github.com/orgs/" + encodedOwner + "/packages?package_type=container&per_page=100");
        }

        HttpResponse<String> okResponse = null;
        int lastStatus = 404;
        for (String apiUrl : candidates) {
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(apiUrl))
                    .timeout(TIMEOUT)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "tidecheck")
                    .GET();
            applyCredentialHeader(req, credential, true);
            HttpResponse<String> res = http.send(req.build());
            lastStatus = res.statusCode();
            if (lastStatus >= 200 && lastStatus < 300) {
                okResponse = res;
                break;
            }
        }
        if (okResponse == null) {
            return new CatalogResult(
                    List.of(),
                    "GitHub API returned HTTP " + lastStatus
                            + " (verify the owner path and that your token has 'read:packages' scope)");
        }

        List<String> discovered = new ArrayList<>();
        JsonNode packages = mapper.readTree(okResponse.body());
        boolean truncated = packages.size() >= 100;
        for (JsonNode pkg : packages) {
            String pkgName = pkg.path("name").asText();
            String pkgOwner = pkg.path("owner").path("login").asText(owner);
            if (pkgOwner.isBlank() || pkgName.isBlank()) {
                continue;
            }
            String repoPath = pkgOwner + "/" + pkgName;
            List<String> tags = listGhcrTags(repoPath, credential);
            if (tags.size() >= 10) {
                truncated = true;
            }
            if (tags.isEmpty()) {
                discovered.add("ghcr.io/" + repoPath);
            } else {
                for (String tag : tags) {
                    discovered.add("ghcr.io/" + repoPath + ":" + tag);
                }
            }
        }
        return new CatalogResult(discovered, "Discovered " + discovered.size() + " image(s)", truncated);
    }

    private List<String> listGhcrTags(String repoPath, String credential)
            throws IOException, InterruptedException {
        HttpResponse<String> tagsRes = sendWithOciAuth(
                "https://ghcr.io/v2/" + repoPath.toLowerCase(Locale.ROOT) + "/tags/list?n=" + MAX_TAGS_PER_REPO,
                credential);
        if (tagsRes.statusCode() < 200 || tagsRes.statusCode() >= 300) {
            return List.of();
        }
        JsonNode tags = mapper.readTree(tagsRes.body()).path("tags");
        if (!tags.isArray() || tags.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        int count = 0;
        for (JsonNode tag : tags) {
            if (count++ >= 10) break;
            result.add(tag.asText());
        }
        return result;
    }

    private CatalogResult discoverGitLab(String rawUrl, String credential)
            throws IOException, InterruptedException {
        URI base = normalizeBaseUri(rawUrl);
        String apiUrl = base.getScheme() + "://" + base.getAuthority() + "/api/v4/registry/repositories?tags=true&per_page=25";
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(apiUrl)).timeout(TIMEOUT).GET();
        if (credential != null && !credential.isBlank()) {
            String token = credential.contains(":") ? credential.substring(credential.indexOf(':') + 1) : credential;
            req.header("PRIVATE-TOKEN", token);
        }
        HttpResponse<String> res = http.send(req.build());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            return new CatalogResult(List.of(), "GitLab API returned HTTP " + res.statusCode());
        }
        List<String> discovered = new ArrayList<>();
        JsonNode repositories = mapper.readTree(res.body());
        boolean truncated = repositories.size() >= 25;
        for (JsonNode repo : repositories) {
            String location = repo.path("location").asText();
            JsonNode tags = repo.path("tags");
            if (tags.isArray() && !tags.isEmpty()) {
                for (JsonNode tag : tags) {
                    discovered.add(location + ":" + tag.path("name").asText());
                }
            }
        }
        return new CatalogResult(discovered, "Discovered " + discovered.size() + " image(s)", truncated);
    }

    private HttpResponse<String> sendWithOciAuth(String url, String credential)
            throws IOException, InterruptedException {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET();
        applyCredentialHeader(req, credential, false);
        HttpResponse<String> res = http.send(req.build());
        if (res.statusCode() != 401) {
            return res;
        }
        String wwwAuth = res.headers().firstValue("WWW-Authenticate").orElse("");
        if (!wwwAuth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return res;
        }
        String token = fetchBearerToken(wwwAuth.substring(7), credential);
        if (token == null || token.isBlank()) {
            return res;
        }
        HttpRequest authReq = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return http.send(authReq);
    }

    private String fetchBearerToken(String challenge, String credential)
            throws IOException, InterruptedException {
        Matcher matcher = BEARER_PARAM.matcher(challenge);
        String realm = null;
        String service = null;
        String scope = null;
        while (matcher.find()) {
            switch (matcher.group(1)) {
                case "realm" -> realm = matcher.group(2);
                case "service" -> service = matcher.group(2);
                case "scope" -> scope = matcher.group(2);
                default -> { }
            }
        }
        if (realm == null) return null;
        StringBuilder url = new StringBuilder(realm);
        char sep = realm.contains("?") ? '&' : '?';
        if (service != null) {
            url.append(sep).append("service=").append(URLEncoder.encode(service, StandardCharsets.UTF_8));
            sep = '&';
        }
        if (scope != null) {
            url.append(sep).append("scope=").append(URLEncoder.encode(scope, StandardCharsets.UTF_8));
        }
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url.toString())).timeout(TIMEOUT).GET();
        applyCredentialHeader(req, credential, false);
        HttpResponse<String> res = http.send(req.build());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            return null;
        }
        JsonNode json = mapper.readTree(res.body());
        String token = json.path("token").asText("");
        return token.isBlank() ? json.path("access_token").asText(null) : token;
    }

    private static void applyCredentialHeader(HttpRequest.Builder req, String credential, boolean forceBearer) {
        if (credential == null || credential.isBlank()) {
            return;
        }
        if (!forceBearer) {
            String basicValue = credential.contains(":") ? credential : "oauth2:" + credential;
            String encoded = Base64.getEncoder().encodeToString(basicValue.getBytes(StandardCharsets.UTF_8));
            req.header("Authorization", "Basic " + encoded);
        } else {
            String token = credential.contains(":") ? credential.substring(credential.indexOf(':') + 1) : credential;
            req.header("Authorization", "Bearer " + token);
        }
    }

    private static URI normalizeBaseUri(String rawUrl) {
        String trimmed = rawUrl.trim();
        if (!trimmed.contains("://")) {
            trimmed = "https://" + trimmed;
        }
        return URI.create(trimmed);
    }

    private String decryptCredential(ContainerRegistry registry) {
        if (registry.credentialsEncrypted == null) {
            return null;
        }
        try {
            return new String(cipher.decrypt(registry.credentialsEncrypted), StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            return null;
        }
    }

}

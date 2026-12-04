package io.tidecheck.feature.image.domain;

import java.net.URI;
import java.util.Locale;

/**
 * OCI image reference of the form {@code [host/]repository[:tag][@digest]}.
 *
 * <p>Shared by scan execution, registry catalog access and image handling so registry detection
 * (a dot, a colon or {@code localhost} in the first segment) and normalization live in one place.
 * Host and repository are lower-cased; tag and digest keep their original case because they are
 * case-sensitive.
 */
public record ImageReference(String host, String repository, String tag, String digest) {

    private static final String LOCALHOST = "localhost";

    public ImageReference {
        repository = repository == null ? "" : repository;
    }

    public static ImageReference parse(String raw) {
        if (raw == null) {
            return new ImageReference(null, "", null, null);
        }
        int at = raw.indexOf('@');
        int lastSlash = raw.lastIndexOf('/');
        int tagSearchEnd = at >= 0 ? at : raw.length();
        int tagColon = raw.lastIndexOf(':', tagSearchEnd - 1);
        if (tagColon <= lastSlash) {
            tagColon = -1;
        }

        String digest = at >= 0 ? raw.substring(at + 1) : null;
        String tag = tagColon >= 0 ? raw.substring(tagColon + 1, tagSearchEnd) : null;
        int nameEnd = raw.length();
        if (at >= 0) {
            nameEnd = at;
        }
        if (tagColon >= 0) {
            nameEnd = Math.min(nameEnd, tagColon);
        }

        String name = raw.substring(0, nameEnd);
        int firstSlash = name.indexOf('/');
        String host = null;
        String repository = name;
        if (firstSlash > 0) {
            String first = name.substring(0, firstSlash);
            if (first.contains(".") || first.contains(":") || LOCALHOST.equalsIgnoreCase(first)) {
                host = first.toLowerCase(Locale.ROOT);
                repository = name.substring(firstSlash + 1);
            }
        }
        return new ImageReference(host, repository.toLowerCase(Locale.ROOT), tag, digest);
    }

    /**
     * Lower-cases host and repository while preserving tag and digest. Blank input is returned
     * unchanged so callers can keep their existing null/blank handling.
     */
    public static String normalize(String raw) {
        return raw == null || raw.isBlank() ? raw : parse(raw).normalized();
    }

    public String normalized() {
        StringBuilder value = new StringBuilder();
        if (host != null) {
            value.append(host).append('/');
        }
        value.append(repository);
        if (tag != null) {
            value.append(':').append(tag);
        }
        if (digest != null) {
            value.append('@').append(digest);
        }
        return value.toString();
    }

    /** Extracts the host of a registry URL, or null when the URL cannot be parsed. */
    public static String hostFromUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            String normalized = url.contains("://") ? url : "https://" + url;
            String host = URI.create(normalized).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}

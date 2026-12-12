package io.tidecheck.feature.registry.domain;

import java.util.List;

/**
 * Result of listing the tags of one image repository.
 *
 * <p>{@code truncated} is true when the registry returned at least as many tags as the
 * per-repository cap, so more may exist. The list is never silently incomplete without it.
 */
public record TagsResult(List<String> tags, boolean truncated) {

    public TagsResult {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}

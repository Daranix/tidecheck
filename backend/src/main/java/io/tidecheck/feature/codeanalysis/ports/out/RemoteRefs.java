package io.tidecheck.feature.codeanalysis.ports.out;

import java.util.List;

/** @param defaultBranch may be {@code null} when the server advertises no HEAD symbol. */
public record RemoteRefs(String defaultBranch, List<String> branches) {
}

package io.tidecheck.feature.codeanalysis.ports.out;

import java.util.List;

/** Outbound port for inspecting a remote git repository before saving it. */
public interface GitRemotePort {

    RemoteRefs inspect(String url, String credential);

    /** @param defaultBranch may be {@code null} when the server advertises no HEAD symbol. */
    record RemoteRefs(String defaultBranch, List<String> branches) {
    }
}

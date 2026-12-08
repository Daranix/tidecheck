package io.tidecheck.feature.codeanalysis.ports.out;


/** Outbound port for inspecting a remote git repository before saving it. */
public interface GitRemotePort {

    RemoteRefs inspect(String url, String credential);
}

package io.tidecheck.feature.image.ports.out;

import java.nio.file.Path;

/** Fetches image metadata without a Docker socket. */
public interface ImageFetcher {

    FetchResult fetch(String reference, String architecture);

    FetchResult importArchive(Path archive, String architecture);

}

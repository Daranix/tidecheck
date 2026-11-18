package io.tidecheck.image;

import java.nio.file.Path;

/** Fetches image metadata without a Docker socket. */
public interface ImageFetcher {

    Result fetch(String reference, String architecture);

    Result importArchive(Path archive, String architecture);

    record Result(String digest, long sizeBytes) {
    }
}

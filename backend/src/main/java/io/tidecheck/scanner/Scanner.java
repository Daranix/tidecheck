package io.tidecheck.scanner;

/** Strategy for one pinned scanner binary. Implementations never download at runtime. */
public interface Scanner {

    String name();

    ScanReport scan(ScanTarget target);
}

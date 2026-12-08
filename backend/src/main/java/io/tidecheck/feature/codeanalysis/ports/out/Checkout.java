package io.tidecheck.feature.codeanalysis.ports.out;

import java.nio.file.Path;

public interface Checkout extends AutoCloseable {

    Path directory();

    String commit();

    @Override
    void close();
}

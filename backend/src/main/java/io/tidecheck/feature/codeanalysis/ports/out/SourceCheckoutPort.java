package io.tidecheck.feature.codeanalysis.ports.out;

import java.nio.file.Path;

/** Outbound port for checking out a repository at the analysis branch. */
public interface SourceCheckoutPort {

    Checkout checkout(String url, String branch, String credential);

    interface Checkout extends AutoCloseable {

        Path directory();

        String commit();

        @Override
        void close();
    }
}

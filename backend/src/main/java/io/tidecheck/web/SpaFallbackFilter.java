package io.tidecheck.web;

import io.quarkus.runtime.StartupEvent;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Serves the SPA history fallback when the frontend is bundled into the application (standalone
 * builds). When nginx serves the SPA in front of the backend there is no bundled index and this
 * filter stays inert.
 */
@ApplicationScoped
public class SpaFallbackFilter {

    private static final String SPA_INDEX_RESOURCE = "META-INF/resources/index.html";
    private static final int SPA_FALLBACK_ORDER = -5_000;

    public void register(@Observes StartupEvent event, Router router) {
        if (!hasBundledSpa()) {
            return;
        }
        router.route().order(SPA_FALLBACK_ORDER).handler(rc -> {
            HttpMethod method = rc.request().method();
            if (method != HttpMethod.GET && method != HttpMethod.HEAD) {
                rc.next();
                return;
            }
            if (shouldFallbackToSpa(rc.request().path())) {
                rc.reroute("/index.html");
                return;
            }
            rc.next();
        });
    }

    static boolean shouldFallbackToSpa(String path) {
        if (path == null || path.isEmpty() || "/".equals(path) || "/index.html".equals(path)) {
            return false;
        }
        if ("/api".equals(path) || path.startsWith("/api/")
                || "/q".equals(path) || path.startsWith("/q/")) {
            return false;
        }
        int lastSlash = path.lastIndexOf('/');
        String lastSegment = lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
        return !lastSegment.contains(".");
    }

    private static boolean hasBundledSpa() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        return loader != null && loader.getResource(SPA_INDEX_RESOURCE) != null;
    }
}

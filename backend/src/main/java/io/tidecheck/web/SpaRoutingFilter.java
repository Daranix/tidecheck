package io.tidecheck.web;

import io.quarkus.runtime.StartupEvent;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Adds security and cache headers on static responses and reroutes SPA client-side history paths
 * to {@code /index.html} when bundled under {@code META-INF/resources}.
 */
@ApplicationScoped
public class SpaRoutingFilter {

    private static final String SPA_INDEX_RESOURCE = "META-INF/resources/index.html";
    private static final int SECURITY_HEADERS_ORDER = -10_000;
    private static final int SPA_FALLBACK_ORDER = -5_000;

    public void register(@Observes StartupEvent event, Router router) {
        boolean spaBundled = hasBundledSpa();

        router.route().order(SECURITY_HEADERS_ORDER).handler(rc -> {
            rc.addHeadersEndHandler(ignored -> {
                var headers = rc.response().headers();
                String path = rc.request().path();
                boolean isSwaggerUi = path != null
                        && ("/q/swagger-ui".equals(path) || path.startsWith("/q/swagger-ui/"));
                headers.set("X-Content-Type-Options", "nosniff");
                headers.set("X-Frame-Options", isSwaggerUi ? "SAMEORIGIN" : "DENY");
                headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
                headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");

                if (path != null && path.startsWith("/assets/")) {
                    headers.set("Cache-Control", "public, max-age=31536000, immutable");
                } else if ("/".equals(path) || "/index.html".equals(path)) {
                    headers.set("Cache-Control", "no-cache");
                }
            });
            rc.next();
        });

        router.route().order(SPA_FALLBACK_ORDER).handler(rc -> {
            HttpMethod method = rc.request().method();
            if (!spaBundled || (method != HttpMethod.GET && method != HttpMethod.HEAD)) {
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

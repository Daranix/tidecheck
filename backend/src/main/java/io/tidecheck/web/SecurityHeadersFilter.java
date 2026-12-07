package io.tidecheck.web;

import io.quarkus.runtime.StartupEvent;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * Adds baseline security headers to every HTTP response. Static files and the SPA are served by
 * nginx in front of the application, so this only covers the API and the Quarkus management
 * endpoints.
 */
@ApplicationScoped
public class SecurityHeadersFilter {

    private static final int SECURITY_HEADERS_ORDER = -10_000;

    public void register(@Observes StartupEvent event, Router router) {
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
            });
            rc.next();
        });
    }
}

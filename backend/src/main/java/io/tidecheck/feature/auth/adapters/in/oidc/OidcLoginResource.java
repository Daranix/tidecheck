package io.tidecheck.feature.auth.adapters.in.oidc;

import io.tidecheck.feature.auth.domain.OidcClaims;
import io.tidecheck.feature.auth.domain.OidcDeniedException;
import io.tidecheck.feature.auth.domain.IssuedSession;
import io.tidecheck.feature.auth.domain.AuthSource;
import io.tidecheck.feature.auth.application.OidcSettings;
import io.tidecheck.feature.auth.application.oidc.OidcAccountService;
import io.quarkus.oidc.IdToken;
import io.quarkus.oidc.UserInfo;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import io.tidecheck.domain.User;
import io.tidecheck.feature.auth.adapters.in.AuthResponses;
import io.tidecheck.feature.auth.application.AuthService;
import io.tidecheck.feature.auth.application.SessionService;
import io.vertx.ext.web.Router;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;

/**
 * OpenID Connect sign-in adapter.
 *
 * <p>When SSO is disabled, requests to {@code /api/auth/oidc/*} are stopped before Quarkus HTTP
 * authentication runs and answered with {@code 401 {"error":"unauthorized"}}. When SSO is enabled,
 * {@code quarkus-oidc} drives the authorization code flow with state, nonce, and PKCE, and this
 * endpoint exchanges the authenticated provider identity for the standard {@code tidecheck_session}
 * cookie.
 */
@Path("/api/auth/oidc")
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class OidcLoginResource {

    private static final int OIDC_DISABLED_GUARD_ORDER = -10_000;

    private final OidcSettings oidcSettings;
    private final OidcAccountService oidcAccountService;
    private final AuthService authService;
    private final SessionService sessionService;
    private final SecurityIdentity securityIdentity;
    private final Instance<UserInfo> userInfoInstance;

    @Inject
    @IdToken
    Instance<JsonWebToken> idTokenInstance;

    void registerDisabledGuard(@Observes StartupEvent event, Router router) {
        router.route("/api/auth/oidc/*").order(OIDC_DISABLED_GUARD_ORDER).handler(rc -> {
            if (!oidcSettings.enabled()) {
                rc.response()
                        .setStatusCode(401)
                        .putHeader("Content-Type", "application/json")
                        .end("{\"error\":\"unauthorized\"}");
                return;
            }
            rc.next();
        });
    }

    @GET
    @Path("/login")
    @Authenticated
    @APIResponse(responseCode = "302", description = "Redirect after successful or denied OIDC resolution")
    @APIResponse(responseCode = "401", description = "OIDC is disabled or authentication is missing")
    @APIResponse(responseCode = "403", description = "OIDC access denied")
    public Response login() {
        if (!oidcSettings.enabled()) {
            return AuthResponses.unauthorized();
        }

        JsonWebToken idToken = resolveIdToken();
        UserInfo userInfo = resolveUserInfo();

        String issuer = firstNonBlank(
                idToken != null ? idToken.getIssuer() : null,
                claimString(idToken, "iss"));
        String subject = firstNonBlank(
                idToken != null ? idToken.getSubject() : null,
                claimString(idToken, "sub"),
                userInfo != null ? userInfo.getSubject() : null);
        String email = firstNonBlank(
                claimString(idToken, "email"),
                userInfo != null ? userInfo.getEmail() : null);
        boolean emailVerified = claimBoolean(idToken, "email_verified")
                || (userInfo != null && Boolean.TRUE.equals(userInfo.getBoolean("email_verified")));
        String preferredUsername = firstNonBlank(
                claimString(idToken, "preferred_username"),
                userInfo != null ? userInfo.getPreferredUserName() : null);
        String displayName = firstNonBlank(
                claimString(idToken, "name"),
                userInfo != null ? userInfo.getName() : null,
                userInfo != null ? userInfo.getDisplayName() : null);

        OidcClaims claims = new OidcClaims(
                issuer, subject, email, emailVerified, preferredUsername, displayName);

        try {
            User user = oidcAccountService.resolve(claims);
            IssuedSession issued = sessionService.create(user.id, SessionService.ABSOLUTE_TTL);
            String access = authService.issueAccess(
                    user.username, AuthSource.OIDC, user.sessionEpoch, issued.session().jtid);
            return Response.status(Response.Status.FOUND)
                    .location(URI.create("/"))
                    .cookie(authService.accessCookie(access))
                    .cookie(authService.refreshCookie(
                            issued.refreshToken(), Math.toIntExact(SessionService.ABSOLUTE_TTL.getSeconds())))
                    .build();
        } catch (OidcDeniedException denied) {
            return Response.status(Response.Status.FOUND)
                    .location(URI.create("/login?error=" + denied.denial().queryValue()))
                    .build();
        }
    }

    private JsonWebToken resolveIdToken() {
        if (idTokenInstance != null && idTokenInstance.isResolvable()) {
            JsonWebToken candidate = idTokenInstance.get();
            if (candidate != null && candidate.getClaimNames() != null && !candidate.getClaimNames().isEmpty()) {
                return candidate;
            }
        }
        if (securityIdentity != null && securityIdentity.getPrincipal() instanceof JsonWebToken jwt) {
            return jwt;
        }
        return null;
    }

    private UserInfo resolveUserInfo() {
        if (userInfoInstance != null && userInfoInstance.isResolvable()) {
            UserInfo candidate = userInfoInstance.get();
            if (candidate != null && candidate.getJsonObject() != null) {
                return candidate;
            }
        }
        if (securityIdentity != null) {
            Object attr = securityIdentity.getAttribute("userinfo");
            if (attr instanceof UserInfo info) {
                return info;
            }
        }
        return null;
    }

    private static String claimString(JsonWebToken token, String claimName) {
        if (token == null) {
            return null;
        }
        Object raw = token.getClaim(claimName);
        if (raw == null) {
            return null;
        }
        if (raw instanceof JsonString jsonString) {
            return jsonString.getString();
        }
        if (raw instanceof JsonValue jsonValue && jsonValue.getValueType() == JsonValue.ValueType.NULL) {
            return null;
        }
        return raw.toString();
    }

    private static boolean claimBoolean(JsonWebToken token, String claimName) {
        if (token == null) {
            return false;
        }
        Object raw = token.getClaim(claimName);
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof JsonValue jsonValue) {
            return jsonValue.getValueType() == JsonValue.ValueType.TRUE;
        }
        return raw != null && "true".equalsIgnoreCase(raw.toString().trim());
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}

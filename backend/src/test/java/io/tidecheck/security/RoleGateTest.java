package io.tidecheck.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.domain.User;
import io.tidecheck.security.oidc.OidcSettings;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import java.security.Principal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RoleGateTest {

    private static final String SECRET = "test-session-secret-at-least-thirty-two-bytes";

    private AuthService authService;
    private UserService userService;
    private ApiKeyService apiKeyService;
    private SessionFilter sessionFilter;
    private AdminOnlyFilter adminOnlyFilter;

    @BeforeEach
    void setUp() {
        authService = new AuthService(SECRET, Duration.ofHours(1), "tidecheck_session", false);
        userService = mock(UserService.class);
        apiKeyService = mock(ApiKeyService.class);
        sessionFilter = new SessionFilter(authService, userService, apiKeyService);
        adminOnlyFilter = new AdminOnlyFilter();
    }

    @Test
    void anonymousApiRequestIsRejectedWith401() {
        ContainerRequestContext ctx = mockContext("GET", "api/settings", Map.of(), null);

        sessionFilter.filter(ctx);

        ArgumentCaptor<Response> aborted = ArgumentCaptor.forClass(Response.class);
        verify(ctx).abortWith(aborted.capture());
        assertEquals(401, aborted.getValue().getStatus());
        assertEquals(Map.of("error", "unauthorized"), aborted.getValue().getEntity());
    }

    @Test
    void publicAuthPathsBypassSessionFilter() {
        for (String[] pathAndMethod : new String[][] {
                {"POST", "api/auth/login"},
                {"GET", "api/auth/config"},
                {"GET", "api/auth/oidc/login"}
        }) {
            ContainerRequestContext ctx = mockContext(pathAndMethod[0], pathAndMethod[1], Map.of(), null);
            sessionFilter.filter(ctx);
            verify(ctx, never()).abortWith(any());
        }
    }

    @Test
    void validSessionResolvesDbRoleImmediatelyAndPopulatesContext() {
        User user = new User();
        user.username = "ada";
        user.role = User.Role.MEMBER;
        user.status = User.Status.ACTIVE;
        user.sessionEpoch = 0;

        String token = authService.issueSession("ada", AuthService.Source.LOCAL, 0);
        when(userService.forSession("ada", 0)).thenReturn(Optional.of(user));

        AtomicReference<SecurityContext> capturedSecurity = new AtomicReference<>();
        ContainerRequestContext ctx = mockContext(
                "GET",
                "api/settings",
                Map.of("tidecheck_session", new Cookie.Builder("tidecheck_session").value(token).build()),
                capturedSecurity);

        sessionFilter.filter(ctx);

        verify(ctx, never()).abortWith(any());
        verify(ctx).setProperty("tidecheck.role", User.Role.MEMBER);
        assertNotNull(capturedSecurity.get());
        assertEquals("ada", capturedSecurity.get().getUserPrincipal().getName());
        assertTrue(capturedSecurity.get().isUserInRole("MEMBER"));
        assertFalse(capturedSecurity.get().isUserInRole("ADMIN"));

        // Immediate promotion in DB takes effect on next request without re-issuing token
        user.role = User.Role.ADMIN;
        ContainerRequestContext ctx2 = mockContext(
                "PUT",
                "api/settings/general",
                Map.of("tidecheck_session", new Cookie.Builder("tidecheck_session").value(token).build()),
                capturedSecurity);

        sessionFilter.filter(ctx2);

        verify(ctx2).setProperty("tidecheck.role", User.Role.ADMIN);
        assertTrue(capturedSecurity.get().isUserInRole("ADMIN"));
    }

    @Test
    void apiKeyBearerAndHeaderAuthenticateAdminAndRejectInvalidKeys() {
        User admin = new User();
        admin.username = "admin";
        admin.role = User.Role.ADMIN;
        admin.status = User.Status.ACTIVE;

        String validKey = "tc_12345678_abcdefghijklmnopqrstuvwxyz012345";
        when(apiKeyService.authenticate(validKey)).thenReturn(Optional.of(admin));

        AtomicReference<SecurityContext> capturedSecurity = new AtomicReference<>();
        ContainerRequestContext bearerCtx = mockContext(
                "POST", "api/mcp", Map.of(), capturedSecurity);
        when(bearerCtx.getHeaderString("Authorization")).thenReturn("Bearer " + validKey);

        sessionFilter.filter(bearerCtx);

        verify(bearerCtx, never()).abortWith(any());
        assertNotNull(capturedSecurity.get());
        assertEquals("admin", capturedSecurity.get().getUserPrincipal().getName());
        assertEquals("API_KEY", capturedSecurity.get().getAuthenticationScheme());
        assertTrue(capturedSecurity.get().isUserInRole("ADMIN"));

        ContainerRequestContext headerCtx = mockContext(
                "GET", "api/images", Map.of(), capturedSecurity);
        when(headerCtx.getHeaderString("X-API-Key")).thenReturn(validKey);
        sessionFilter.filter(headerCtx);
        verify(headerCtx, never()).abortWith(any());

        ContainerRequestContext invalidCtx = mockContext(
                "POST", "api/mcp", Map.of(), capturedSecurity);
        when(invalidCtx.getHeaderString("X-API-Key")).thenReturn("tc_bad_key_1234567890");
        sessionFilter.filter(invalidCtx);
        ArgumentCaptor<Response> aborted = ArgumentCaptor.forClass(Response.class);
        verify(invalidCtx).abortWith(aborted.capture());
        assertEquals(401, aborted.getValue().getStatus());
    }

    @Test
    void adminOnlyFilterBlocksMemberAndAllowsAdmin() {
        ContainerRequestContext noAuthCtx = mock(ContainerRequestContext.class);
        adminOnlyFilter.filter(noAuthCtx);
        ArgumentCaptor<Response> noAuthResp = ArgumentCaptor.forClass(Response.class);
        verify(noAuthCtx).abortWith(noAuthResp.capture());
        assertEquals(403, noAuthResp.getValue().getStatus());
        assertEquals(Map.of("error", "forbidden"), noAuthResp.getValue().getEntity());

        ContainerRequestContext memberCtx = mockWithRole("ada", "MEMBER");
        adminOnlyFilter.filter(memberCtx);
        ArgumentCaptor<Response> memberResp = ArgumentCaptor.forClass(Response.class);
        verify(memberCtx).abortWith(memberResp.capture());
        assertEquals(403, memberResp.getValue().getStatus());
        assertEquals(Map.of("error", "forbidden"), memberResp.getValue().getEntity());

        ContainerRequestContext adminCtx = mockWithRole("admin", "ADMIN");
        adminOnlyFilter.filter(adminCtx);
        verify(adminCtx, never()).abortWith(any());
    }

    @Test
    void authResourceIncludesRoleInLoginMeAndPasswordResponses() {
        User admin = new User();
        admin.username = "admin";
        admin.role = User.Role.ADMIN;
        admin.status = User.Status.ACTIVE;
        admin.sessionEpoch = 1;
        admin.passwordHash = PasswordHasher.hash("admin-password-123".toCharArray());

        when(userService.authenticate(org.mockito.ArgumentMatchers.eq("admin"), any()))
                .thenReturn(Optional.of(admin));
        when(userService.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(userService.changeOwnPassword(org.mockito.ArgumentMatchers.eq("admin"), any(), any()))
                .thenReturn(admin);

        OidcSettings oidcSettings = new OidcSettings(false, "", "", "", "SSO", true, false);
        AuthResource resource = new AuthResource(authService, userService, oidcSettings);

        Response loginResp = resource.login(
                new AuthResource.LoginRequest("admin", "admin-password-123".toCharArray()));
        assertEquals(200, loginResp.getStatus());
        assertEquals(Map.of("username", "admin", "role", User.Role.ADMIN), loginResp.getEntity());
        assertTrue(loginResp.getCookies().containsKey("tidecheck_session"));

        SecurityContext secCtx = securityContext("admin", "ADMIN", "LOCAL");
        Response meResp = resource.me(secCtx);
        assertEquals(200, meResp.getStatus());
        @SuppressWarnings("unchecked")
        Map<String, Object> meBody = (Map<String, Object>) meResp.getEntity();
        assertEquals("admin", meBody.get("username"));
        assertEquals(User.Role.ADMIN, meBody.get("role"));
        assertEquals("LOCAL", meBody.get("authSource"));
        assertEquals(true, meBody.get("hasPassword"));

        Response pwResp = resource.changePassword(
                new AuthResource.ChangePasswordRequest(
                        "admin-password-123".toCharArray(),
                        "new-admin-password-123".toCharArray()),
                secCtx);
        assertEquals(200, pwResp.getStatus());
        assertEquals(Map.of("username", "admin", "role", User.Role.ADMIN), pwResp.getEntity());
        assertTrue(pwResp.getCookies().containsKey("tidecheck_session"));
    }

    private static ContainerRequestContext mockContext(
            String method,
            String path,
            Map<String, Cookie> cookies,
            AtomicReference<SecurityContext> capturedSecurity) {
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getPath()).thenReturn(path);
        when(ctx.getUriInfo()).thenReturn(uriInfo);
        when(ctx.getMethod()).thenReturn(method);
        when(ctx.getCookies()).thenReturn(cookies);
        if (capturedSecurity != null) {
            org.mockito.Mockito.doAnswer(inv -> {
                capturedSecurity.set(inv.getArgument(0));
                return null;
            }).when(ctx).setSecurityContext(any());
        }
        return ctx;
    }

    private static ContainerRequestContext mockWithRole(String username, String role) {
        ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        SecurityContext sc = securityContext(username, role, "LOCAL");
        when(ctx.getSecurityContext()).thenReturn(sc);
        return ctx;
    }

    private static SecurityContext securityContext(String username, String role, String scheme) {
        return new SecurityContext() {
            @Override
            public Principal getUserPrincipal() {
                return () -> username;
            }

            @Override
            public boolean isUserInRole(String candidate) {
                return role.equals(candidate);
            }

            @Override
            public boolean isSecure() {
                return false;
            }

            @Override
            public String getAuthenticationScheme() {
                return scheme;
            }
        };
    }
}

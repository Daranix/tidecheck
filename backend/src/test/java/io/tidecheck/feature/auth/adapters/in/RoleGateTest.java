package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.domain.IssuedSession;
import io.tidecheck.feature.auth.domain.AuthSource;
import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.auth.application.UserService;
import io.tidecheck.feature.auth.application.ClientAccess;
import io.tidecheck.feature.auth.application.PasswordHasher;
import io.tidecheck.feature.auth.application.SessionService;
import io.tidecheck.feature.auth.application.ApiKeyService;
import io.tidecheck.feature.auth.domain.AuthenticatedKey;
import io.tidecheck.feature.auth.domain.AccessDeniedException;
import io.tidecheck.feature.auth.application.AuthService;
import jakarta.interceptor.InvocationContext;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.tidecheck.domain.User;
import io.tidecheck.domain.UserSession;
import io.tidecheck.feature.auth.application.OidcSettings;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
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

    @BeforeEach
    void setUp() {
        authService = new AuthService(SECRET, Duration.ofHours(1), "tc_access", "tc_refresh", false);
        userService = mock(UserService.class);
        apiKeyService = mock(ApiKeyService.class);
        sessionFilter = new SessionFilter(authService, userService, apiKeyService);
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

        String token = authService.issueAccess("ada", AuthSource.LOCAL, 0, "jtid-1");
        when(userService.forSession("ada", 0)).thenReturn(Optional.of(user));

        AtomicReference<SecurityContext> capturedSecurity = new AtomicReference<>();
        ContainerRequestContext ctx = mockContext(
                "GET",
                "api/settings",
                Map.of("tc_access", new Cookie.Builder("tc_access").value(token).build()),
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
                Map.of("tc_access", new Cookie.Builder("tc_access").value(token).build()),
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
        when(apiKeyService.authenticate(validKey)).thenReturn(Optional.of(
                new AuthenticatedKey(admin, java.util.Set.of("rest:read", "mcp:read"))));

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

    @RequiresRole(User.Role.ADMIN)
    private String adminOnlyMethod() {
        return "ok";
    }

    @RequiresScope(ApiScope.REST_ADMIN)
    private String adminScopeMethod() {
        return "ok";
    }

    @Test
    void roleInterceptorBlocksMembersAndAllowsAdmins() throws Exception {
        ClientAccess access = new ClientAccess();
        RoleInterceptor interceptor = new RoleInterceptor();
        interceptor.access = access;
        InvocationContext context = mock(InvocationContext.class);
        when(context.getMethod()).thenReturn(RoleGateTest.class.getDeclaredMethod("adminOnlyMethod"));
        when(context.proceed()).thenReturn("ok");

        access.set(User.Role.MEMBER, Set.of(), false);
        assertThrows(AccessDeniedException.class, () -> interceptor.check(context));

        access.set(User.Role.ADMIN, Set.of(), false);
        assertEquals("ok", interceptor.check(context));
    }

    @Test
    void scopeInterceptorRequiresTheScopeOnlyForApiKeys() throws Exception {
        ClientAccess access = new ClientAccess();
        ScopeInterceptor interceptor = new ScopeInterceptor();
        interceptor.access = access;
        InvocationContext context = mock(InvocationContext.class);
        when(context.getMethod()).thenReturn(RoleGateTest.class.getDeclaredMethod("adminScopeMethod"));
        when(context.proceed()).thenReturn("ok");

        access.set(User.Role.ADMIN, Set.of("rest:read"), true);
        assertThrows(AccessDeniedException.class, () -> interceptor.check(context));

        access.set(User.Role.ADMIN, Set.of("rest:admin"), true);
        assertEquals("ok", interceptor.check(context));

        access.set(User.Role.ADMIN, Set.of(), false);
        assertEquals("ok", interceptor.check(context));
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
        SessionService sessionService = mock(SessionService.class);
        UserSession currentSession = new UserSession();
        currentSession.jtid = "jtid-1";
        currentSession.expiresAt = Instant.now().plus(Duration.ofDays(1));
        when(sessionService.create(any(), any()))
                .thenReturn(new IssuedSession(currentSession, "refresh-token"));
        AuthResource resource = new AuthResource(authService, userService, oidcSettings, sessionService);

        Response loginResp = resource.login(
                new AuthResource.LoginRequest("admin", "admin-password-123".toCharArray(), false));
        assertEquals(200, loginResp.getStatus());
        assertEquals(new AuthResource.LoginView("admin", User.Role.ADMIN), loginResp.getEntity());
        assertTrue(loginResp.getCookies().containsKey("tc_access"));
        assertTrue(loginResp.getCookies().containsKey("tc_refresh"));

        SecurityContext secCtx = securityContext("admin", "ADMIN", "LOCAL");
        Response meResp = resource.me(secCtx);
        assertEquals(200, meResp.getStatus());
        AuthResource.SessionView meBody = (AuthResource.SessionView) meResp.getEntity();
        assertEquals("admin", meBody.username());
        assertEquals(User.Role.ADMIN, meBody.role());
        assertEquals("LOCAL", meBody.authSource());
        assertTrue(meBody.hasPassword());

        Response pwResp = resource.changePassword(
                new AuthResource.ChangePasswordRequest(
                        "admin-password-123".toCharArray(),
                        "new-admin-password-123".toCharArray()),
                secCtx);
        assertEquals(200, pwResp.getStatus());
        assertEquals(new AuthResource.LoginView("admin", User.Role.ADMIN), pwResp.getEntity());
        assertTrue(pwResp.getCookies().containsKey("tc_access"));
        assertTrue(pwResp.getCookies().containsKey("tc_refresh"));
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

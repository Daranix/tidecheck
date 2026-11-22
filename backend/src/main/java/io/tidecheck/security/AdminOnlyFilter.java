package io.tidecheck.security;

import io.tidecheck.domain.User;
import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;

/** Rejects non-administrators before a {@link AdminOnly} resource method runs. */
@AdminOnly
@Provider
@Priority(Priorities.AUTHORIZATION)
public class AdminOnlyFilter implements ContainerRequestFilter {

    @Override
    public void filter(ContainerRequestContext context) {
        SecurityContext securityContext = context.getSecurityContext();
        if (securityContext == null
                || securityContext.getUserPrincipal() == null
                || !securityContext.isUserInRole(User.Role.ADMIN.name())) {
            context.abortWith(AuthResponses.forbidden());
        }
    }
}

package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.application.ClientAccess;
import io.tidecheck.feature.auth.domain.AccessDeniedException;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;

/** Enforces {@link RequiresRole} declaratively on any CDI bean method or class. */
@Interceptor
@RequiresRole
@jakarta.annotation.Priority(jakarta.interceptor.Interceptor.Priority.PLATFORM_BEFORE + 100)
public class RoleInterceptor {

    @Inject
    ClientAccess access;

    @AroundInvoke
    public Object check(InvocationContext context) throws Exception {
        RequiresRole required = context.getMethod().getAnnotation(RequiresRole.class);
        if (required == null) {
            required = context.getMethod().getDeclaringClass().getAnnotation(RequiresRole.class);
        }
        if (required != null && !access.hasRole(required.value())) {
            throw new AccessDeniedException("forbidden");
        }
        return context.proceed();
    }
}

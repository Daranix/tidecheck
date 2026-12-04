package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.application.ClientAccess;
import io.tidecheck.feature.auth.domain.AccessDeniedException;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;

/** Enforces {@link RequiresScope} declaratively on any CDI bean method or class. */
@Interceptor
@RequiresScope
@jakarta.annotation.Priority(jakarta.interceptor.Interceptor.Priority.PLATFORM_BEFORE + 200)
public class ScopeInterceptor {

    @Inject
    ClientAccess access;

    @AroundInvoke
    public Object check(InvocationContext context) throws Exception {
        RequiresScope required = context.getMethod().getAnnotation(RequiresScope.class);
        if (required == null) {
            required = context.getMethod().getDeclaringClass().getAnnotation(RequiresScope.class);
        }
        if (required != null && !access.hasScope(required.value())) {
            throw new AccessDeniedException("missing scope: " + required.value().value());
        }
        return context.proceed();
    }
}

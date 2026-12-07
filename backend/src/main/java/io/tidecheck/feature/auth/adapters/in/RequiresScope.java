package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.domain.ApiScope;
import jakarta.interceptor.InterceptorBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import jakarta.enterprise.util.Nonbinding;

/** Declarative PAT capability gate enforced by {@link ScopeInterceptor}. */
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequiresScope {

    @Nonbinding ApiScope value() default ApiScope.REST_READ;
}

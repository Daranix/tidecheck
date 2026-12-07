package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.domain.User;
import jakarta.interceptor.InterceptorBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import jakarta.enterprise.util.Nonbinding;

/** Declarative role gate enforced by {@link RoleInterceptor}. */
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequiresRole {

    @Nonbinding User.Role value() default User.Role.MEMBER;
}

package io.tidecheck.security;

import jakarta.ws.rs.NameBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Name binding for resources that require the {@code ADMIN} role.
 *
 * <p>A name-bound request filter is used instead of {@code @RolesAllowed} because the JAX-RS
 * annotation is evaluated against the CDI security identity, while Tidecheck authorizes from the
 * {@link jakarta.ws.rs.core.SecurityContext} that {@link SessionFilter} builds. One source of
 * truth beats two.
 */
@NameBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface AdminOnly {
}

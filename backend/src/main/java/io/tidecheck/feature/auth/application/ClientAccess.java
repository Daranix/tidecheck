package io.tidecheck.feature.auth.application;

import io.tidecheck.feature.auth.domain.ApiScope;
import io.tidecheck.feature.auth.adapters.in.SessionFilter;
import io.tidecheck.domain.User;
import jakarta.enterprise.context.RequestScoped;
import java.util.Set;

/**
 * Per-request access facts resolved by {@link SessionFilter}: the account role, the API key
 * scopes and whether the caller authenticated with an API key.
 */
@RequestScoped
public class ClientAccess {

    private Set<String> roles = Set.of();
    private Set<String> scopes = Set.of();
    private boolean apiKey;

    public void set(User.Role role, Set<String> scopes, boolean apiKey) {
        this.roles = role == null ? Set.of() : Set.of(role.name());
        this.scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
        this.apiKey = apiKey;
    }

    public boolean hasRole(User.Role role) {
        return role != null && roles.contains(role.name());
    }

    /** Session callers are bounded by their role; API keys also need the explicit scope. */
    public boolean hasScope(ApiScope scope) {
        return !apiKey || scopes.contains(scope.value());
    }
}

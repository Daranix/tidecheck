package io.tidecheck.feature.auth.domain;

import io.tidecheck.domain.User;
import java.util.Set;

/** Resolved owner of an API key plus the capabilities that key grants. */
public record AuthenticatedKey(User user, Set<String> scopes) {
}

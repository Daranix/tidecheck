package io.tidecheck.feature.auth.ports.out;

import io.tidecheck.domain.User;
import java.util.List;

public record UserPage(List<User> items, long totalItems) {
}

package io.tidecheck.feature.auth.domain;

import io.tidecheck.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public record UpdateUser(
        String username,
        @Size(max = 128) String displayName,
        @Email(message = "Email is not valid") @Size(max = 320) String email,
        User.Role role,
        User.Status status) {

    public UpdateUser(String username, String email, User.Role role, User.Status status) {
        this(username, null, email, role, status);
    }
}

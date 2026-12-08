package io.tidecheck.feature.auth.domain;

import io.tidecheck.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterUser(
        @NotBlank(message = "Username is required") @Size(max = 128) String username,
        @Size(max = 128) String displayName,
        @Email(message = "Email is not valid") @Size(max = 320) String email,
        User.Role role,
        @NotNull(message = "Password is required") char[] password) {

    public RegisterUser(String username, String email, User.Role role, char[] password) {
        this(username, null, email, role, password);
    }
}

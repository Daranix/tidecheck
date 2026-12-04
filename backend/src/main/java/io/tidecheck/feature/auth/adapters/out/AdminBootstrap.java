package io.tidecheck.feature.auth.adapters.out;

import io.tidecheck.feature.auth.application.UserService;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Seeds the first operator on startup so a fresh database is immediately usable.
 * Credentials come from {@code tidecheck.auth.bootstrap.*} and are only used when the
 * account does not exist yet.
 */
@ApplicationScoped
public class AdminBootstrap {

    private static final Logger LOG = Logger.getLogger(AdminBootstrap.class);

    private final UserService users;
    private final String username;
    private final String password;

    @Inject
    public AdminBootstrap(
            UserService users,
            @ConfigProperty(name = "tidecheck.auth.bootstrap.username", defaultValue = "admin")
            String username,
            @ConfigProperty(name = "tidecheck.auth.bootstrap.password", defaultValue = "admin")
            String password) {
        this.users = users;
        this.username = username;
        this.password = password;
    }

    void onStart(@Observes StartupEvent event) {
        try {
            users.ensureBootstrapUser(username, password);
        } catch (RuntimeException exception) {
            LOG.errorf(exception, "Unable to seed the bootstrap operator '%s'", username);
        }
    }
}

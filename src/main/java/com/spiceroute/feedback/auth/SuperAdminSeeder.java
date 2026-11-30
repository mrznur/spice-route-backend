
package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class SuperAdminSeeder implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(SuperAdminSeeder.class);

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final String email;
    private final String password;

    public SuperAdminSeeder(
            UserRepository users,
            PasswordEncoder encoder,
            @Value("${app.superadmin.email}") String email,
            @Value("${app.superadmin.password}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.existsByRole(Role.SUPER_ADMIN)) {
            log.info("A platform admin already exists. Skipping local seeding.");
            return;
        }

        if (email.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                    "SUPERADMIN_EMAIL and SUPERADMIN_PASSWORD must be configured for local seeding."
            );
        }

        if (password.length() < 12) {
            throw new IllegalStateException(
                    "Local superadmin password must contain at least 12 characters."
            );
        }

        String normalizedEmail = email.trim().toLowerCase();

        if (!normalizedEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalStateException(
                    "SUPERADMIN_EMAIL must be a valid email address."
            );
        }

        if (users.existsByEmail(normalizedEmail)) {
            throw new IllegalStateException(
                    "The configured superadmin email already belongs to another account."
            );
        }

        User admin = new User();
        admin.setName("Platform Admin");
        admin.setEmail(normalizedEmail);
        admin.setPasswordHash(encoder.encode(password));
        admin.setRole(Role.SUPER_ADMIN);

        users.save(admin);

        log.info("Created local platform admin '{}'.", normalizedEmail);
    }
}

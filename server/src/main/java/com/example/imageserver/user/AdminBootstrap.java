package com.example.imageserver.user;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Makes sure an administrator exists on startup.
 * <ul>
 *     <li>{@code app.security.admin.password} set: creates the admin if missing, or resets its
 *     password if it does not match (so a forgotten password can be reset via APP_ADMIN_PASSWORD),
 *     and ensures the role ADMIN.</li>
 *     <li>No password set and no users yet: creates the admin with a generated password and logs it once.</li>
 *     <li>No password set and users exist: does nothing.</li>
 * </ul>
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AdminProperties properties;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder, AdminProperties properties) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String username = StringUtils.hasText(properties.username()) ? properties.username().trim() : "admin";
        String password = properties.password();

        if (StringUtils.hasText(password)) {
            ensureAdmin(username, password);
        } else if (users.count() == 0) {
            String generated = generatePassword();
            users.save(new User(username, passwordEncoder.encode(generated), Role.ADMIN));
            log.warn("Generated password for admin user '{}': {}   (shown only once; set APP_ADMIN_PASSWORD to choose your own)",
                    username, generated);
        }
    }

    private void ensureAdmin(String username, String password) {
        User user = users.findByUsername(username).orElse(null);
        if (user == null) {
            users.save(new User(username, passwordEncoder.encode(password), Role.ADMIN));
            log.info("Created admin user '{}' from APP_ADMIN_PASSWORD", username);
            return;
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())
                || passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(password));
            log.info("Updated the password of admin user '{}' from APP_ADMIN_PASSWORD", username);
        }
        if (user.getRole() != Role.ADMIN) {
            user.setRole(Role.ADMIN);
            log.info("Gave user '{}' the role ADMIN", username);
        }
        users.save(user);
    }

    /** 24 random bytes = 192 bits, URL-safe Base64 (32 characters). */
    private static String generatePassword() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}

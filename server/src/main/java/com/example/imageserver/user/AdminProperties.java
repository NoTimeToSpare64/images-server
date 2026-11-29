package com.example.imageserver.user;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The administrator account that is ensured on startup (see {@link AdminBootstrap}).
 *
 * @param username set with APP_ADMIN_USERNAME, default "admin"
 * @param password set with APP_ADMIN_PASSWORD; when empty, a password is generated (and logged)
 *                 only if there are no users yet
 */
@ConfigurationProperties("app.security.admin")
public record AdminProperties(@DefaultValue("admin") String username, String password) {
}

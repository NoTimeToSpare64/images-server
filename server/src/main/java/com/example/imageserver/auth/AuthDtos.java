package com.example.imageserver.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;

public final class AuthDtos {

    private static final AuthenticationTrustResolver TRUST_RESOLVER = new AuthenticationTrustResolverImpl();

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank(message = "Username is required") String username,
            @NotBlank(message = "Password is required") String password
    ) {
    }

    /** Who is logged in. Anonymous: authenticated=false, username=null, admin=false. */
    public record AuthStatus(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean authenticated,
            @Schema(description = "null when not logged in", nullable = true) String username,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean admin
    ) {
        static final AuthStatus ANONYMOUS = new AuthStatus(false, null, false);

        static AuthStatus of(Authentication authentication) {
            if (!TRUST_RESOLVER.isAuthenticated(authentication)) {
                return ANONYMOUS;
            }
            boolean admin = authentication.getAuthorities().stream()
                    .anyMatch(a -> SecurityConfig.ADMIN_AUTHORITY.equals(a.getAuthority()));
            return new AuthStatus(true, authentication.getName(), admin);
        }
    }
}

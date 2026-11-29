package com.example.imageserver.config;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.stream.Stream;

/**
 * Documents the two ways to authenticate, and marks the operations that require an
 * administrator (all writes under /api, plus bulk upload progress).
 */
@Configuration
@SecurityScheme(name = OpenApiConfig.BASIC_AUTH, type = SecuritySchemeType.HTTP, scheme = "basic",
        description = "HTTP Basic with an administrator account (no CSRF token needed)")
@SecurityScheme(name = OpenApiConfig.COOKIE_AUTH, type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.COOKIE,
        paramName = "JSESSIONID",
        description = "Session from POST /api/auth/login; writes also need the X-XSRF-TOKEN header")
public class OpenApiConfig {

    static final String BASIC_AUTH = "basicAuth";
    static final String COOKIE_AUTH = "cookieAuth";

    @Bean
    OpenApiCustomizer adminOperations() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, item) -> {
                if (!path.startsWith("/api/") || path.startsWith("/api/auth/")) {
                    return;
                }
                Stream.of(item.getPost(), item.getPut(), item.getPatch(), item.getDelete())
                        .forEach(OpenApiConfig::requireAdmin);
                if (path.startsWith("/api/images/bulk/")) {
                    requireAdmin(item.getGet());
                }
            });
        };
    }

    private static void requireAdmin(Operation operation) {
        if (operation != null) {
            operation.addSecurityItem(new SecurityRequirement().addList(BASIC_AUTH));
            operation.addSecurityItem(new SecurityRequirement().addList(COOKIE_AUTH));
        }
    }
}

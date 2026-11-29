package com.example.imageserver.auth;

import com.example.imageserver.auth.AuthDtos.AuthStatus;
import com.example.imageserver.auth.AuthDtos.LoginRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();
    private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();

    public AuthController(AuthenticationManager authenticationManager,
                          SecurityContextRepository securityContextRepository,
                          SessionAuthenticationStrategy sessionStrategy) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.sessionStrategy = sessionStrategy;
        this.logoutHandler.setSecurityContextRepository(securityContextRepository);
    }

    @GetMapping("/me")
    @Operation(summary = "Who is logged in",
            description = "Always 200. Also sets the XSRF-TOKEN cookie; send its value in the X-XSRF-TOKEN "
                    + "header with every POST/PUT/PATCH/DELETE (including login and logout).")
    public AuthStatus me() {
        return AuthStatus.of(contextHolder.getContext().getAuthentication());
    }

    @PostMapping("/login")
    @Operation(summary = "Log in",
            description = "Starts a session (cookie JSESSIONID). Requires the X-XSRF-TOKEN header. "
                    + "Wrong credentials: 401 with title 'Login failed'.")
    public AuthStatus login(@Valid @RequestBody LoginRequest login,
                            HttpServletRequest request, HttpServletResponse response) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(login.username(), login.password()));
        } catch (AuthenticationException e) {
            throw new LoginFailedException();
        }
        sessionStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        contextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        return AuthStatus.of(authentication);
    }

    @PostMapping("/logout")
    @Operation(summary = "Log out",
            description = "Ends the session. Requires the X-XSRF-TOKEN header. Also succeeds when not logged in.")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        logoutHandler.logout(request, response, contextHolder.getContext().getAuthentication());
        return ResponseEntity.noContent().build();
    }
}

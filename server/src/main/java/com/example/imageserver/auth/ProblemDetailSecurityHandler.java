package com.example.imageserver.auth;

import com.example.imageserver.common.GlobalExceptionHandler;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;

/**
 * Turns security errors (raised in the filter chain, before any controller runs) into the same
 * RFC 9457 Problem Details as the rest of the API, by handing them to Spring MVC's exception
 * resolvers, which end up in {@link GlobalExceptionHandler}.
 *
 * <p>Deliberately sends no {@code WWW-Authenticate} header on 401, so browsers do not show their
 * native login popup.</p>
 */
@Component
public class ProblemDetailSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final AuthenticationTrustResolver TRUST_RESOLVER = new AuthenticationTrustResolverImpl();
    private static final RequestMatcher AUTH_ENDPOINTS = PathPatternRequestMatcher.pathPattern("/api/auth/**");

    private final HandlerExceptionResolver resolver;

    public ProblemDetailSecurityHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    /** Not logged in (or wrong HTTP Basic credentials): 401. */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException ex) throws IOException {
        resolve(request, response, ex);
    }

    /** Logged in without the required role, or a CSRF failure: 403. */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException ex) throws IOException {
        // The CSRF check runs before authorization. For a visitor who is not logged in, a write
        // without a CSRF token would fail with 401 anyway, and "log in" is the more useful answer.
        // The auth endpoints themselves (login/logout) keep the CSRF error.
        if (ex instanceof CsrfException
                && !TRUST_RESOLVER.isAuthenticated(SecurityContextHolder.getContext().getAuthentication())
                && !AUTH_ENDPOINTS.matches(request)) {
            resolve(request, response, new InsufficientAuthenticationException("Not logged in", ex));
            return;
        }
        resolve(request, response, ex);
    }

    private void resolve(HttpServletRequest request, HttpServletResponse response, Exception ex) throws IOException {
        ModelAndView mav = resolver.resolveException(request, response, null, ex);
        if (mav == null && !response.isCommitted()) {
            response.sendError(ex instanceof AuthenticationException
                    ? HttpServletResponse.SC_UNAUTHORIZED : HttpServletResponse.SC_FORBIDDEN);
        }
    }
}

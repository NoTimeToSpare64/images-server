package com.example.imageserver.common;

import com.example.imageserver.auth.LoginFailedException;
import com.example.imageserver.image.DuplicateImageException;
import com.example.imageserver.storage.StorageException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Converts errors to RFC 9457 "Problem Details" JSON, so the Vue client can
 * always expect the same error format ({@code title}, {@code detail} and, for
 * validation errors, {@code errors}). Spring's own errors (invalid parameters,
 * unreadable JSON, ...) are also returned as Problem Details via
 * {@link ResponseEntityExceptionHandler}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Not found", ex.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    ProblemDetail badRequest(BadRequestException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Bad request", ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    ProblemDetail conflict(ConflictException ex) {
        return problem(HttpStatus.CONFLICT, "Conflict", ex.getMessage());
    }

    /** 409 with the id of the existing image, so the client can link to it. */
    @ExceptionHandler(DuplicateImageException.class)
    ProblemDetail duplicate(DuplicateImageException ex) {
        ProblemDetail pd = problem(HttpStatus.CONFLICT, "Image already exists", ex.getMessage());
        pd.setProperty("existingImageId", ex.getExistingImageId());
        return pd;
    }

    /** Validation errors from both @RequestBody (JSON) and @ModelAttribute (multipart). */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getFieldErrors().forEach(e -> errors.putIfAbsent(e.getField(), e.getDefaultMessage()));
        ProblemDetail pd = problem(HttpStatus.BAD_REQUEST, "Validation failed", "One or more fields are invalid");
        pd.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(pd);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(MissingServletRequestPartException ex, HttpHeaders headers,
                                                                     HttpStatusCode status, WebRequest request) {
        return ResponseEntity.badRequest().body(
                problem(HttpStatus.BAD_REQUEST, "Bad request", "Required part '" + ex.getRequestPartName() + "' is missing"));
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex, HttpHeaders headers,
                                                                          HttpStatusCode status, WebRequest request) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(
                problem(HttpStatus.CONTENT_TOO_LARGE, "File too large", "The file is larger than allowed"));
    }

    @ExceptionHandler(TooManyRequestsException.class)
    ProblemDetail tooManyRequests(TooManyRequestsException ex) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "Too many requests", ex.getMessage());
    }

    @ExceptionHandler(ServiceBusyException.class)
    ProblemDetail busy(ServiceBusyException ex) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Service busy", ex.getMessage());
    }

    @ExceptionHandler(FileTooLargeException.class)
    ProblemDetail fileTooLarge(FileTooLargeException ex) {
        return problem(HttpStatus.CONTENT_TOO_LARGE, "File too large", ex.getMessage());
    }

    @ExceptionHandler(StorageException.class)
    ProblemDetail storage(StorageException ex) {
        log.error("Storage error", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Storage error", "The file could not be processed");
    }

    /** Wrong username or password on POST /api/auth/login. */
    @ExceptionHandler(LoginFailedException.class)
    ProblemDetail loginFailed(LoginFailedException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Login failed", ex.getMessage());
    }

    /*
     * The security handlers below are called from the security filter chain
     * (ProblemDetailSecurityHandler), so security errors look like every other error.
     * No WWW-Authenticate header is sent, so browsers do not show their login popup.
     */

    /** Not logged in, or wrong HTTP Basic credentials. */
    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail unauthorized(AuthenticationException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", "Log in as an administrator to do this.");
    }

    /** Logged in, but not an administrator. */
    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail forbidden(AccessDeniedException ex) {
        return problem(HttpStatus.FORBIDDEN, "Forbidden", "Only administrators can do this.");
    }

    /** Missing or wrong X-XSRF-TOKEN header. */
    @ExceptionHandler(CsrfException.class)
    ProblemDetail csrf(CsrfException ex) {
        return problem(HttpStatus.FORBIDDEN, "Forbidden", "Invalid or missing CSRF token. Reload the page and try again.");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        return pd;
    }
}

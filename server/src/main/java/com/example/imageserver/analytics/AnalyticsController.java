package com.example.imageserver.analytics;

import com.example.imageserver.analytics.AnalyticsDtos.AnalyticsResponse;
import com.example.imageserver.analytics.AnalyticsDtos.VisitRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@Tag(name = "Analytics")
public class AnalyticsController {

    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    private final AnalyticsService service;

    public AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @PostMapping("/api/visits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Record a page view or image view",
            description = "Sent by the web client. Public (with the CSRF token), always 204: bots, "
                    + "administrators, Do Not Track / Global Privacy Control and too many requests are "
                    + "silently ignored. No IP address or cookie is stored.")
    public void recordVisit(@Valid @RequestBody VisitRequest visit, HttpServletRequest request,
                            Authentication authentication) {
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> ADMIN_AUTHORITY.equals(a.getAuthority()));
        boolean doNotTrack = "1".equals(request.getHeader("DNT")) || "1".equals(request.getHeader("Sec-GPC"));
        service.record(visit, new AnalyticsService.Requester(
                request.getRemoteAddr(), request.getHeader(HttpHeaders.USER_AGENT), doNotTrack, admin));
    }

    @GetMapping("/api/analytics")
    @Operation(summary = "Visitor statistics (administrators only)",
            description = "From 'from' up to and including 'to' (days in app.analytics.time-zone); "
                    + "default: the last 30 days. At most " + AnalyticsService.MAX_DAYS + " days.")
    public AnalyticsResponse statistics(
            @Parameter(description = "First day, e.g. 2026-11-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Last day (inclusive); default today")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.statistics(from, to);
    }
}

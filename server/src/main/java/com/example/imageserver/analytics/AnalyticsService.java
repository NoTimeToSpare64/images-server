package com.example.imageserver.analytics;

import com.example.imageserver.analytics.AnalyticsDtos.AnalyticsResponse;
import com.example.imageserver.analytics.AnalyticsDtos.Counts;
import com.example.imageserver.analytics.AnalyticsDtos.DayCounts;
import com.example.imageserver.analytics.AnalyticsDtos.ImageCount;
import com.example.imageserver.analytics.AnalyticsDtos.NamedCount;
import com.example.imageserver.analytics.AnalyticsDtos.PageCount;
import com.example.imageserver.analytics.AnalyticsDtos.VisitRequest;
import com.example.imageserver.analytics.AnalyticsDtos.VisitType;
import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.common.RateLimiter;
import com.example.imageserver.image.Image;
import com.example.imageserver.image.ImageRepository;
import com.example.imageserver.image.ImageUrls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Records page views and image views, and summarizes them for the admin dashboard.
 *
 * <p>Privacy: no cookies, and neither the IP address nor the full User-Agent is stored; a visitor is
 * an anonymous hash that changes every day ({@link VisitorHasher}). Bots, logged-in administrators
 * and visitors with Do Not Track or Global Privacy Control are not recorded. Visits are deleted after
 * app.analytics.retention.</p>
 */
@Service
public class AnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsService.class);

    /** Longest period the dashboard can ask for */
    static final int MAX_DAYS = 366;
    private static final int TOP = 10;
    private static final int MAX_PATH_LENGTH = 255;
    private static final int DELETE_BATCH = 10_000;

    /** Where a visit comes from, taken from the HTTP request (not from the request body). */
    public record Requester(String ip, String userAgent, boolean doNotTrack, boolean admin) {
    }

    private final JdbcTemplate jdbc;
    private final ImageRepository images;
    private final AnalyticsProperties properties;
    private final VisitorHasher hasher;
    /** At most app.analytics.max-events-per-minute recorded visits per IP address */
    private final RateLimiter rateLimiter;
    private final Clock clock;

    public AnalyticsService(JdbcTemplate jdbc, ImageRepository images, AnalyticsProperties properties,
                            VisitorHasher hasher) {
        this.jdbc = jdbc;
        this.images = images;
        this.properties = properties;
        this.hasher = hasher;
        this.rateLimiter = new RateLimiter(properties.maxEventsPerMinute(), Duration.ofMinutes(1));
        this.clock = Clock.systemUTC();
    }

    /** Records a visit, or silently ignores it (bot, admin, Do Not Track, too many, disabled). */
    @Transactional
    public void record(VisitRequest visit, Requester from) {
        String path = normalizePath(visit.path());
        if (visit.type() == VisitType.IMAGE && visit.imageId() == null) {
            throw new BadRequestException("imageId is required for an IMAGE visit");
        }
        if (!properties.enabled() || from.admin() || from.doNotTrack() || UserAgents.isBot(from.userAgent())) {
            return;
        }
        Instant now = clock.instant();
        if (!rateLimiter.tryAcquire(from.ip(), now.toEpochMilli())) {
            return;
        }
        UUID imageId = visit.type() == VisitType.IMAGE ? visit.imageId() : null;
        if (imageId != null && !images.existsById(imageId)) {
            return; // e.g. deleted in the meantime
        }
        LocalDate day = LocalDate.ofInstant(now, properties.timeZone());
        UserAgents.Client client = UserAgents.parse(from.userAgent());
        jdbc.update("""
                        insert into visit_events (day, occurred_at, type, path, image_id, referrer_host,
                                                  visitor_hash, browser, os, device)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                day, LocalDateTime.ofInstant(now, ZoneOffset.UTC), visit.type().name(), path,
                imageId == null ? null : toBytes(imageId), referrerHost(visit.referrer()),
                hasher.hash(day, from.ip(), from.userAgent()), client.browser(), client.os(), client.device());
    }

    /** Statistics from {@code from} up to and including {@code to}; default: the last 30 days. */
    @Transactional(readOnly = true)
    public AnalyticsResponse statistics(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock.withZone(properties.timeZone()));
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(29);
        if (start.isAfter(end)) {
            throw new BadRequestException("'from' must not be after 'to'");
        }
        if (start.plusDays(MAX_DAYS).isBefore(end.plusDays(1))) {
            throw new BadRequestException("The period can be at most " + MAX_DAYS + " days");
        }

        Map<LocalDate, DayCounts> perDay = jdbc.query("""
                        select day, sum(type = 'PAGE') page_views, sum(type = 'IMAGE') image_views,
                               count(distinct visitor_hash) visitors
                        from visit_events where day between ? and ? group by day""",
                (rs, n) -> new DayCounts(rs.getObject("day", LocalDate.class), rs.getLong("page_views"),
                        rs.getLong("image_views"), rs.getLong("visitors")),
                start, end).stream().collect(Collectors.toMap(DayCounts::date, Function.identity()));
        List<DayCounts> days = start.datesUntil(end.plusDays(1))
                .map(d -> perDay.getOrDefault(d, new DayCounts(d, 0, 0, 0)))
                .toList();
        Counts totals = new Counts(
                days.stream().mapToLong(DayCounts::pageViews).sum(),
                days.stream().mapToLong(DayCounts::imageViews).sum(),
                days.stream().mapToLong(DayCounts::visitors).sum());

        List<PageCount> topPages = jdbc.query("""
                        select path, count(*) views, count(distinct day, visitor_hash) visitors
                        from visit_events where type = 'PAGE' and day between ? and ?
                        group by path order by views desc, path limit ?""",
                (rs, n) -> new PageCount(rs.getString("path"), rs.getLong("views"), rs.getLong("visitors")),
                start, end, TOP);

        return new AnalyticsResponse(start, end, totals, days, topPages, topImages(start, end),
                namedCounts("referrer_host", start, end, TOP),
                namedCounts("browser", start, end, null),
                namedCounts("os", start, end, null),
                namedCounts("device", start, end, null));
    }

    private List<ImageCount> topImages(LocalDate start, LocalDate end) {
        record Row(UUID id, long views, long visitors) {
        }
        List<Row> rows = jdbc.query("""
                        select image_id, count(*) views, count(distinct day, visitor_hash) visitors
                        from visit_events where type = 'IMAGE' and image_id is not null and day between ? and ?
                        group by image_id order by views desc limit ?""",
                (rs, n) -> new Row(fromBytes(rs.getBytes("image_id")), rs.getLong("views"), rs.getLong("visitors")),
                start, end, TOP);
        Map<UUID, Image> found = images.findAllById(rows.stream().map(Row::id).toList()).stream()
                .collect(Collectors.toMap(Image::getId, Function.identity()));
        return rows.stream()
                .map(r -> new ImageCount(r.id(), ImageUrls.summary(found.get(r.id())), r.views(), r.visitors()))
                .toList();
    }

    /** Visitors per value of a column (only called with the fixed column names above). */
    private List<NamedCount> namedCounts(String column, LocalDate start, LocalDate end, Integer limit) {
        String sql = """
                select %1$s name, count(distinct day, visitor_hash) visitors
                from visit_events where %1$s is not null and day between ? and ?
                group by %1$s order by visitors desc, name""".formatted(column);
        Object[] args = limit == null ? new Object[]{start, end} : new Object[]{start, end, limit};
        return jdbc.query(limit == null ? sql : sql + " limit ?",
                (rs, n) -> new NamedCount(rs.getString("name"), rs.getLong("visitors")), args);
    }

    /** Deletes visits older than app.analytics.retention: every night, and once after startup. */
    @Scheduled(cron = "0 30 3 * * *")
    @EventListener(ApplicationReadyEvent.class)
    public void deleteExpired() {
        LocalDate cutoff = LocalDate.now(clock.withZone(properties.timeZone()))
                .minusDays(properties.retention().toDays());
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.update("delete from visit_events where day < ? limit " + DELETE_BATCH, cutoff);
            total += deleted;
        } while (deleted == DELETE_BATCH);
        if (total > 0) {
            log.info("Deleted {} visits from before {}", total, cutoff);
        }
    }

    /** "/gallery?search=x#top" -> "/gallery"; must be a path of this site. */
    static String normalizePath(String raw) {
        String path = raw.strip();
        int end = path.length();
        for (char c : new char[]{'?', '#'}) {
            int i = path.indexOf(c);
            if (i >= 0) end = Math.min(end, i);
        }
        path = path.substring(0, end);
        if (!path.startsWith("/") || path.startsWith("//")) {
            throw new BadRequestException("path must be a path of this site, such as /gallery");
        }
        return path.length() > MAX_PATH_LENGTH ? path.substring(0, MAX_PATH_LENGTH) : path;
    }

    /** "https://www.google.com/search?q=..." -> "www.google.com"; null when missing or not a web URL. */
    static String referrerHost(String referrer) {
        if (referrer == null || referrer.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(referrer.strip());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (host == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            return host.length() > MAX_PATH_LENGTH ? null : host;
        } catch (Exception e) {
            return null;
        }
    }

    /** Same byte order as Hibernate's BINARY(16) UUID columns. */
    private static byte[] toBytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static UUID fromBytes(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new UUID(buffer.getLong(), buffer.getLong());
    }
}

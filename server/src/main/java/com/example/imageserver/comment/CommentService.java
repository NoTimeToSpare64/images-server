package com.example.imageserver.comment;

import com.example.imageserver.comment.CommentDtos.CommentRequest;
import com.example.imageserver.comment.CommentDtos.CommentResponse;
import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.common.NotFoundException;
import com.example.imageserver.common.RateLimiter;
import com.example.imageserver.common.TooManyRequestsException;
import com.example.imageserver.image.ImageRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Comments on images. Anyone may comment with a name of their choice (no account needed); comments
 * are visible right away and administrators can delete them. Against spam: a limit per IP address,
 * and a hidden "website" field that only bots fill in.
 */
@Service
@Transactional(readOnly = true)
public class CommentService {

    public static final int MAX_NAME_LENGTH = 50;
    public static final int MAX_TEXT_LENGTH = 2000;
    /** Most comments returned for one image (oldest first) */
    static final int MAX_LIST = 500;

    /** Who is commenting, taken from the HTTP request: an IP address, and the username of a logged-in admin. */
    public record Author(String ip, String adminUsername) {
        boolean admin() {
            return adminUsername != null;
        }
    }

    private final CommentRepository comments;
    private final ImageRepository images;
    private final RateLimiter perMinute;
    private final RateLimiter perHour;

    public CommentService(CommentRepository comments, ImageRepository images, CommentProperties properties) {
        this.comments = comments;
        this.images = images;
        this.perMinute = new RateLimiter(properties.maxPerMinute(), Duration.ofMinutes(1));
        this.perHour = new RateLimiter(properties.maxPerHour(), Duration.ofHours(1));
    }

    public List<CommentResponse> list(UUID imageId) {
        requireImage(imageId);
        return comments.findByImageIdOrderByCreatedAtAscIdAsc(imageId, PageRequest.of(0, MAX_LIST)).stream()
                .map(CommentResponse::of)
                .toList();
    }

    @Transactional
    public CommentResponse add(UUID imageId, CommentRequest request, Author author) {
        requireImage(imageId);
        String text = normalizeText(request.text());
        String name = normalizeName(request.name());
        if (author.admin() && name.isEmpty()) {
            name = author.adminUsername();
        }
        if (name.isEmpty()) {
            throw new BadRequestException("Enter your name");
        }
        if (text.isEmpty()) {
            throw new BadRequestException("Write a comment");
        }
        Comment comment = new Comment(imageId, truncate(name, MAX_NAME_LENGTH), text, author.admin());
        if (request.website() != null && !request.website().isBlank()) {
            // a bot: pretend it worked, but store nothing
            return new CommentResponse(UUID.randomUUID(), imageId, comment.getAuthorName(), text, false, Instant.now());
        }
        if (!author.admin()) {
            long now = System.currentTimeMillis();
            if (!perMinute.tryAcquire(author.ip(), now) || !perHour.tryAcquire(author.ip(), now)) {
                throw new TooManyRequestsException("You are commenting too quickly. Please wait a moment.");
            }
        }
        return CommentResponse.of(comments.save(comment));
    }

    @Transactional
    public void delete(UUID id) {
        if (!comments.existsById(id)) {
            throw new NotFoundException("Comment with id " + id + " does not exist");
        }
        comments.deleteById(id);
    }

    private void requireImage(UUID imageId) {
        if (!images.existsById(imageId)) {
            throw new NotFoundException("Image with id " + imageId + " does not exist");
        }
    }

    /** One line, single spaces. */
    static String normalizeName(String raw) {
        return raw == null ? "" : raw.strip().replaceAll("\\s+", " ");
    }

    /** Keeps line breaks, but at most one empty line in a row and no spaces at the ends. */
    static String normalizeText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
        return truncate(text, MAX_TEXT_LENGTH);
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}

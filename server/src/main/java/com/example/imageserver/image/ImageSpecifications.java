package com.example.imageserver.image;

import com.example.imageserver.character.Character;
import com.example.imageserver.tag.Tag;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Building blocks for searching/filtering images. A {@code null} result means "no filter". */
final class ImageSpecifications {

    private ImageSpecifications() {
    }

    static Specification<Image> nameContains(String search) {
        return contains("name", search);
    }

    static Specification<Image> artistContains(String artist) {
        return contains("artist", artist);
    }

    /** Searches both make and model, e.g. "canon" or "iphone". */
    static Specification<Image> cameraContains(String camera) {
        return (root, query, cb) -> {
            if (camera == null || camera.isBlank()) return null;
            String pattern = "%" + escape(camera.toLowerCase().trim()) + "%";
            return cb.or(
                    cb.like(cb.lower(root.get("cameraMake")), pattern, '\\'),
                    cb.like(cb.lower(root.get("cameraModel")), pattern, '\\'));
        };
    }

    /** Image shows ANY of the given characters. */
    static Specification<Image> hasAnyCharacter(Collection<UUID> characterIds) {
        return (root, query, cb) -> {
            if (characterIds == null || characterIds.isEmpty()) return null;
            Subquery<UUID> sq = query.subquery(UUID.class);
            Root<Image> image = sq.from(Image.class);
            Join<Image, Character> c = image.join("characters");
            sq.select(image.get("id")).where(c.get("id").in(characterIds));
            return root.get("id").in(sq);
        };
    }

    /** true = only images without any character. */
    static Specification<Image> withoutCharacter(Boolean noCharacter) {
        return (root, query, cb) -> !Boolean.TRUE.equals(noCharacter)
                ? null
                : cb.isEmpty(root.get("characters"));
    }

    static Specification<Image> favorite(Boolean favorite) {
        return (root, query, cb) -> favorite == null ? null : cb.equal(root.get("favorite"), favorite);
    }

    /** Image must have ALL of the given tags. */
    static Specification<Image> hasAllTags(Set<String> tags) {
        return (root, query, cb) -> {
            if (tags == null || tags.isEmpty()) return null;
            List<Predicate> predicates = new ArrayList<>();
            for (String tag : tags) {
                Subquery<UUID> sq = query.subquery(UUID.class);
                Root<Image> image = sq.from(Image.class);
                Join<Image, Tag> t = image.join("tags");
                sq.select(image.get("id")).where(cb.equal(t.get("name"), tag));
                predicates.add(root.get("id").in(sq));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /** createdAt >= start of 'from' (inclusive). */
    static Specification<Image> createdFrom(LocalDate from, ZoneId zone) {
        return (root, query, cb) -> from == null
                ? null
                : cb.greaterThanOrEqualTo(root.get("createdAt"), from.atStartOfDay(zone).toInstant());
    }

    /** createdAt < start of the day after 'to' (so 'to' is inclusive). */
    static Specification<Image> createdTo(LocalDate to, ZoneId zone) {
        return (root, query, cb) -> to == null
                ? null
                : cb.lessThan(root.get("createdAt"), to.plusDays(1).atStartOfDay(zone).toInstant());
    }

    /** takenAt is local camera time, so compare without a time zone. */
    static Specification<Image> takenFrom(LocalDate from) {
        return (root, query, cb) -> from == null
                ? null
                : cb.greaterThanOrEqualTo(root.get("takenAt"), from.atStartOfDay());
    }

    static Specification<Image> takenTo(LocalDate to) {
        return (root, query, cb) -> to == null
                ? null
                : cb.lessThan(root.get("takenAt"), to.plusDays(1).atStartOfDay());
    }

    private static Specification<Image> contains(String field, String value) {
        return (root, query, cb) -> value == null || value.isBlank()
                ? null
                : cb.like(cb.lower(root.get(field)), "%" + escape(value.toLowerCase().trim()) + "%", '\\');
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}

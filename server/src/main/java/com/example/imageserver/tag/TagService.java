package com.example.imageserver.tag;

import com.example.imageserver.common.BadRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class TagService {

    public static final int MAX_TAGS_PER_IMAGE = 20;
    public static final int MAX_TAG_LENGTH = 50;

    private final TagRepository tags;

    public TagService(TagRepository tags) {
        this.tags = tags;
    }

    public List<TagResponse> list(String search, int limit) {
        String q = search == null || search.isBlank() ? null : normalize(search);
        return tags.findWithCounts(q, PageRequest.of(0, Math.clamp(limit, 1, 200)));
    }

    /** Converts tag names to (existing or new) tags. */
    @Transactional
    public Set<Tag> resolve(Collection<String> names) {
        Set<String> normalized = normalizeAll(names);
        if (normalized.isEmpty()) {
            return new HashSet<>();
        }
        Set<Tag> result = new HashSet<>(tags.findByNameIn(normalized));
        Set<String> existing = result.stream().map(Tag::getName).collect(Collectors.toSet());
        for (String name : normalized) {
            if (!existing.contains(name)) {
                result.add(tags.save(new Tag(name)));
            }
        }
        return result;
    }

    @Transactional
    public void deleteUnused() {
        tags.deleteUnused();
    }

    /** Normalizes a list of names. Empty/null returns an empty set. */
    public static Set<String> normalizeAll(Collection<String> names) {
        if (names == null) {
            return Set.of();
        }
        Set<String> result = new TreeSet<>();
        for (String raw : names) {
            if (raw == null) continue;
            // also support "sea,evening" in a single field
            for (String part : raw.split(",")) {
                String n = normalize(part);
                if (n.isEmpty()) continue;
                if (n.length() > MAX_TAG_LENGTH) {
                    throw new BadRequestException("Tag '" + n + "' is longer than " + MAX_TAG_LENGTH + " characters");
                }
                result.add(n);
            }
        }
        if (result.size() > MAX_TAGS_PER_IMAGE) {
            throw new BadRequestException("At most " + MAX_TAGS_PER_IMAGE + " tags per image");
        }
        return result;
    }

    static String normalize(String name) {
        return name == null ? "" : name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}

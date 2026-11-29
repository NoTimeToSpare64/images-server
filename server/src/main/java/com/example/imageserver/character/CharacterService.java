package com.example.imageserver.character;

import com.example.imageserver.character.CharacterDtos.CharacterRequest;
import com.example.imageserver.character.CharacterDtos.CharacterResponse;
import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.common.ConflictException;
import com.example.imageserver.common.NotFoundException;
import com.example.imageserver.common.PageResponse;
import com.example.imageserver.common.SortSanitizer;
import com.example.imageserver.image.Image;
import com.example.imageserver.image.ImageRepository;
import com.example.imageserver.image.ImageUrls;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class CharacterService {

    /** Maximum number of characters linked to a single image. */
    public static final int MAX_CHARACTERS_PER_IMAGE = 50;

    private static final Set<String> SORTABLE = Set.of("name", "createdAt");
    private static final Set<String> TEXT_FIELDS = Set.of("name");

    private final CharacterRepository characters;
    private final ImageRepository images;
    private final EntityManager em;

    public CharacterService(CharacterRepository characters, ImageRepository images, EntityManager em) {
        this.characters = characters;
        this.images = images;
        this.em = em;
    }

    // ---------- reading ----------

    /** Optionally searches (case-insensitive, contains) in the name and the aliases. */
    public PageResponse<CharacterResponse> list(String search, Pageable pageable) {
        Pageable safe = SortSanitizer.sanitize(pageable, SORTABLE, TEXT_FIELDS, Sort.by("name"));
        Page<Character> page = (search == null || search.isBlank())
                ? characters.findAll(safe)
                : characters.search("%" + escapeLike(search.trim().toLowerCase(Locale.ROOT)) + "%", safe);
        Map<UUID, Long> counts = imageCounts(page.getContent().stream().map(Character::getId).toList());
        return PageResponse.of(page, c -> toResponse(c, counts.getOrDefault(c.getId(), 0L)));
    }

    public CharacterResponse get(UUID id) {
        Character c = find(id);
        return toResponse(c, characters.countImages(id));
    }

    /** 404 if the character does not exist. */
    public Character find(UUID id) {
        return characters.findById(id).orElseThrow(() -> new NotFoundException("Character", id));
    }

    // ---------- writing ----------

    @Transactional
    public CharacterResponse create(CharacterRequest request) {
        String name = request.name().trim();
        if (characters.existsByNameIgnoreCase(name)) {
            throw conflict(name);
        }
        Character c = new Character(name);
        apply(c, name, request);
        Character saved = characters.saveAndFlush(c);
        return toResponse(saved, 0);
    }

    @Transactional
    public CharacterResponse update(UUID id, CharacterRequest request) {
        Character c = find(id);
        String name = request.name().trim();
        if (characters.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw conflict(name);
        }
        apply(c, name, request);
        characters.flush();
        return toResponse(c, characters.countImages(id));
    }

    /**
     * Deletes the character. The images are kept; only their link to the character is removed
     * (image_characters rows, by the database's ON DELETE CASCADE).
     */
    @Transactional
    public void delete(UUID id) {
        Character c = find(id);
        characters.delete(c);
        characters.flush();
        em.clear(); // images loaded in this transaction may still reference the character
    }

    /**
     * Converts character ids (e.g. from an image request) to characters. Null entries and
     * duplicates are ignored. An unknown id gives 400 (it is part of the request body, not the path).
     */
    public Set<Character> resolve(Collection<UUID> ids) {
        Set<UUID> unique = ids == null ? Set.of()
                : ids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (unique.size() > MAX_CHARACTERS_PER_IMAGE) {
            throw new BadRequestException("At most " + MAX_CHARACTERS_PER_IMAGE + " characters per image");
        }
        if (unique.isEmpty()) {
            return new HashSet<>();
        }
        Set<Character> found = new HashSet<>(characters.findAllById(unique));
        if (found.size() != unique.size()) {
            Set<UUID> foundIds = found.stream().map(Character::getId).collect(Collectors.toSet());
            UUID missing = unique.stream().filter(id -> !foundIds.contains(id)).findFirst().orElseThrow();
            throw new BadRequestException("Character with id " + missing + " does not exist");
        }
        return found;
    }

    // ---------- helpers ----------

    private void apply(Character c, String name, CharacterRequest request) {
        c.setName(name);
        c.setDescription(trimToNull(request.description()));
        c.setAliases(normalizeAliases(request.aliases(), name));
        c.setProfileImage(resolveImage(request.profileImageId()));
    }

    private Image resolveImage(UUID imageId) {
        if (imageId == null) {
            return null;
        }
        return images.findById(imageId)
                .orElseThrow(() -> new BadRequestException("Image with id " + imageId + " does not exist"));
    }

    /**
     * Trims the aliases and drops blank ones, duplicates and the character's own name. Two aliases
     * are duplicates when they differ only in case or accents, the same rule the database
     * (utf8mb4_0900_ai_ci) uses for the primary key. The first spelling wins.
     */
    static Set<String> normalizeAliases(List<String> raw, String name) {
        Map<String, String> byKey = new LinkedHashMap<>();
        if (raw != null) {
            String nameKey = comparisonKey(name);
            for (String alias : raw) {
                if (alias == null || alias.isBlank()) continue;
                String trimmed = alias.trim();
                if (trimmed.length() > Character.MAX_ALIAS_LENGTH) {
                    throw new BadRequestException("Alias '" + trimmed + "' is longer than "
                            + Character.MAX_ALIAS_LENGTH + " characters");
                }
                String key = comparisonKey(trimmed);
                if (!key.equals(nameKey)) {
                    byKey.putIfAbsent(key, trimmed);
                }
            }
        }
        if (byKey.size() > Character.MAX_ALIASES) {
            throw new BadRequestException("At most " + Character.MAX_ALIASES + " aliases per character");
        }
        return new LinkedHashSet<>(byKey.values());
    }

    /** Case- and accent-insensitive form, e.g. "Zoë" -> "zoe". */
    private static String comparisonKey(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private CharacterResponse toResponse(Character c, long imageCount) {
        List<String> aliases = c.getAliases().stream()
                .sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()))
                .toList();
        return new CharacterResponse(c.getId(), c.getName(), c.getDescription(), aliases,
                ImageUrls.summary(c.getProfileImage()), imageCount, c.getCreatedAt(), c.getUpdatedAt());
    }

    /** Image counts of a page of characters in one query. */
    private Map<UUID, Long> imageCounts(List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Object[]> rows = em.createQuery(
                        "select c.id, count(i) from Image i join i.characters c where c.id in :ids group by c.id",
                        Object[].class)
                .setParameter("ids", ids)
                .getResultList();
        return rows.stream().collect(Collectors.toMap(r -> (UUID) r[0], r -> (Long) r[1]));
    }

    private static ConflictException conflict(String name) {
        return new ConflictException("A character named '" + name + "' already exists");
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}

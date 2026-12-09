package com.example.imageserver.image;

import com.example.imageserver.character.Character;
import com.example.imageserver.character.CharacterDtos.CharacterSummary;
import com.example.imageserver.character.CharacterService;
import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.common.NotFoundException;
import com.example.imageserver.common.PageResponse;
import com.example.imageserver.common.SortSanitizer;
import com.example.imageserver.image.Image.FileKeys;
import com.example.imageserver.image.ImageDtos.ImageNeighbors;
import com.example.imageserver.image.ImageDtos.ImageRequest;
import com.example.imageserver.image.ImageDtos.ImageResponse;
import com.example.imageserver.image.ImageDtos.ImageSearch;
import com.example.imageserver.common.FileTooLargeException;
import com.example.imageserver.processing.ImageProcessor;
import com.example.imageserver.processing.ImageProperties;
import com.example.imageserver.processing.ImageProcessor.ProcessedImage;
import com.example.imageserver.processing.ImageProcessor.ModernVariants;
import com.example.imageserver.processing.ImageProcessor.Variant;
import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import com.example.imageserver.processing.ImageType;
import com.example.imageserver.image.ImageMetrics.UploadSource;
import com.example.imageserver.storage.ImageStorage;
import com.example.imageserver.storage.StorageException;
import com.example.imageserver.tag.Tag;
import com.example.imageserver.tag.TagService;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@Transactional(readOnly = true)
public class ImageService {

    private static final Set<String> SORTABLE = Set.of("id", "name", "artist", "createdAt", "updatedAt", "takenAt");
    private static final Set<String> TEXT_FIELDS = Set.of("name", "artist");

    private final ImageRepository images;
    private final CharacterService characterService;
    private final TagService tagService;
    private final ImageStorage storage;
    private final ImageProcessor processor;
    private final ImageProperties properties;
    private final ImageMetrics metrics;
    private final ZoneId zone = ZoneId.systemDefault();

    public ImageService(ImageRepository images, CharacterService characterService, TagService tagService,
                        ImageStorage storage, ImageProcessor processor, ImageProperties properties,
                        ImageMetrics metrics) {
        this.images = images;
        this.characterService = characterService;
        this.tagService = tagService;
        this.storage = storage;
        this.processor = processor;
        this.properties = properties;
        this.metrics = metrics;
    }

    // ---------- reading ----------

    public PageResponse<ImageResponse> list(ImageSearch s, Pageable pageable) {
        Pageable safe = SortSanitizer.sanitize(pageable, SORTABLE, TEXT_FIELDS, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Image> page = images.findAll(specification(s), safe);
        return PageResponse.of(page, this::toResponse);
    }

    public ImageResponse get(UUID id) {
        return toResponse(find(id));
    }

    /** Most neighbors per side for {@link #neighbors}. */
    static final int MAX_NEIGHBORS = 10;

    /**
     * The {@code count} images uploaded just before and just after an image, among the images
     * matching the filters (the image itself does not need to match them). Equal upload times are
     * ordered by id, so every image has exactly one place in the order.
     */
    public ImageNeighbors neighbors(UUID id, ImageSearch s, int count) {
        Image current = find(id);
        PageRequest first = PageRequest.of(0, Math.clamp(count, 1, MAX_NEIGHBORS));
        Instant createdAt = current.getCreatedAt();
        Specification<Image> filter = specification(s);

        Specification<Image> before = (root, query, cb) -> cb.or(
                cb.lessThan(root.get("createdAt"), createdAt),
                cb.and(cb.equal(root.get("createdAt"), createdAt), cb.lessThan(root.<UUID>get("id"), id)));
        Specification<Image> after = (root, query, cb) -> cb.or(
                cb.greaterThan(root.get("createdAt"), createdAt),
                cb.and(cb.equal(root.get("createdAt"), createdAt), cb.greaterThan(root.<UUID>get("id"), id)));

        List<ImageResponse> older = images.findAll(filter.and(before),
                        first.withSort(Sort.by(Sort.Direction.DESC, "createdAt", "id")))
                .map(this::toResponse).getContent();
        List<ImageResponse> newer = images.findAll(filter.and(after),
                        first.withSort(Sort.by(Sort.Direction.ASC, "createdAt", "id")))
                .map(this::toResponse).getContent();
        return new ImageNeighbors(older, newer);
    }

    /**
     * Random image matching the filters. With {@code daily=true} it is the same
     * image all day ("image of the day").
     */
    public ImageResponse random(ImageSearch s, boolean daily) {
        Specification<Image> spec = specification(s);
        long count = images.count(spec);
        if (count == 0) {
            throw new NotFoundException("No images found matching the filters");
        }
        long index = daily
                // multiply by a large prime so consecutive days are far apart
                ? Math.floorMod(LocalDate.now(zone).toEpochDay() * 2_654_435_761L, count)
                : ThreadLocalRandom.current().nextLong(count);
        Page<Image> page = images.findAll(spec, PageRequest.of((int) index, 1, Sort.by("id")));
        return toResponse(page.getContent().getFirst());
    }

    /**
     * Loads a file of an image.
     *
     * @param preferredFormats for the thumbnail and medium size: the modern formats (WebP/AVIF) the
     *                         client wants, most preferred first. The first one that exists is served,
     *                         otherwise the regular JPEG/PNG version. Ignored for the original, which
     *                         is always served as stored.
     */
    public FileContent loadFile(UUID id, ImageSize size, List<VariantFormat> preferredFormats) {
        Image image = images.findById(id).orElseThrow(() -> new NotFoundException("Image", id));
        String key = switch (size) {
            case ORIGINAL -> image.getStorageKey();
            case MEDIUM -> image.getMediumKey();
            case THUMBNAIL -> image.getThumbnailKey();
        };
        // Not processed yet (e.g. backfill still running): fall back to the original
        if (size != ImageSize.ORIGINAL && !storage.exists(key)) {
            key = image.getStorageKey();
            size = ImageSize.ORIGINAL;
        }
        if (size != ImageSize.ORIGINAL) {
            for (VariantFormat format : preferredFormats) {
                String modern = image.modernKey(size, format);
                if (modern != null && storage.exists(modern)) {
                    key = modern;
                    break;
                }
            }
        }
        String contentType = size == ImageSize.ORIGINAL
                ? image.getContentType()
                : VariantFormat.fromKey(key).contentType();
        return new FileContent(storage.load(key), contentType, filename(image, size, key), ImageUrls.version(image));
    }

    public record FileContent(Resource resource, String contentType, String filename, String version) {
    }

    // ---------- writing ----------

    @Transactional
    public ImageResponse create(ImageRequest request, MultipartFile file, boolean allowDuplicate) {
        return toResponse(persistNew(readBytes(file), filename(file), request, allowDuplicate, UploadSource.SINGLE));
    }

    /**
     * Creates an image from the raw bytes and returns only its id. Used per file by the
     * bulk upload (its own transaction per image, also outside an HTTP request).
     */
    @Transactional
    public UUID storeNewImage(byte[] bytes, String originalFilename, ImageRequest request,
                              boolean allowDuplicate) {
        return persistNew(bytes, originalFilename, request, allowDuplicate, UploadSource.BULK).getId();
    }

    private Image persistNew(byte[] bytes, String originalFilename, ImageRequest request,
                             boolean allowDuplicate, UploadSource source) {
        checkSize(bytes.length);
        Set<Character> characters = characterService.resolve(request.characterIds()); // validate before processing
        Set<String> tagNames = TagService.normalizeAll(request.tags()); // validate before processing
        ProcessedImage processed = metrics.timeProcessing("upload", () -> processor.process(bytes));
        if (!allowDuplicate) {
            images.findFirstBySha256(processed.sha256()).ifPresent(existing -> {
                throw new DuplicateImageException(existing.getId());
            });
        }

        Image image = new Image(request.name().trim(), request.description(), trimToNull(request.artist()));
        image.setCharacters(characters);
        image.setTags(tagService.resolve(tagNames));
        image.applyFile(storeFiles(processed), originalFilename, processed);
        Image saved = images.saveAndFlush(image);
        afterCommit(() -> metrics.uploaded(source));
        return saved;
    }

    @Transactional
    public ImageResponse update(UUID id, ImageRequest request) {
        Image image = find(id);
        image.setName(request.name().trim());
        image.setDescription(request.description());
        image.setArtist(trimToNull(request.artist()));
        image.setCharacters(characterService.resolve(request.characterIds()));
        image.setTags(tagService.resolve(TagService.normalizeAll(request.tags())));
        images.flush();
        tagService.deleteUnused();
        return toResponse(image);
    }

    /** Replaces only the file; the metadata (name, tags, ...) stays the same. */
    @Transactional
    public ImageResponse replaceFile(UUID id, MultipartFile file, boolean allowDuplicate) {
        Image image = find(id);
        byte[] bytes = readBytes(file);
        ProcessedImage processed = metrics.timeProcessing("replace", () -> processor.process(bytes));
        if (!allowDuplicate) {
            images.findFirstBySha256AndIdNot(processed.sha256(), id).ifPresent(existing -> {
                throw new DuplicateImageException(existing.getId());
            });
        }
        swapFiles(image, processed, filename(file));
        return toResponse(image);
    }

    @Transactional
    public ImageResponse setFavorite(UUID id, boolean favorite) {
        Image image = find(id);
        image.setFavorite(favorite);
        images.flush();
        return toResponse(image);
    }

    @Transactional
    public void delete(UUID id) {
        Image image = find(id);
        String[] keys = image.fileKeys().all();
        images.delete(image);
        images.flush();
        tagService.deleteUnused();
        afterCommit(() -> {
            storage.deleteQuietly(keys);
            metrics.deleted();
        });
    }

    /**
     * Reprocesses the stored original (thumbnails, dimensions, EXIF, GPS removal).
     * Used for images that were uploaded before these features existed.
     */
    @Transactional
    public void reprocess(UUID id) {
        Image image = images.findById(id).orElseThrow(() -> new NotFoundException("Image", id));
        byte[] original = storage.read(image.getStorageKey());
        ProcessedImage processed = metrics.timeProcessing("reprocess", () -> processor.process(original));
        swapFiles(image, processed, image.getOriginalFilename());
    }

    /**
     * Creates the missing WebP/AVIF versions (of the given formats) of an already processed image
     * from its stored original. Returns the formats that were added. Used by the startup backfill.
     */
    @Transactional
    public Set<VariantFormat> generateMissingVariants(UUID id, Set<VariantFormat> formats) {
        Image image = images.findById(id).orElseThrow(() -> new NotFoundException("Image", id));
        if (image.getThumbnailKey() == null) {
            return Set.of(); // not processed at all yet; reprocess() creates everything
        }
        Set<VariantFormat> missing = EnumSet.noneOf(VariantFormat.class);
        for (VariantFormat f : formats) {
            if (f.isModern() && (!storage.exists(image.modernKey(ImageSize.THUMBNAIL, f))
                    || !storage.exists(image.modernKey(ImageSize.MEDIUM, f)))) {
                missing.add(f);
            }
        }
        if (missing.isEmpty()) {
            return Set.of();
        }
        byte[] original = storage.read(image.getStorageKey());
        ModernVariants variants = metrics.timeProcessing("variants",
                () -> processor.renderModernVariants(original, missing));
        String base = baseOf(image.getStorageKey());
        Set<VariantFormat> added = EnumSet.noneOf(VariantFormat.class);
        for (VariantFormat f : missing) {
            Variant thumb = variants.thumbnails().get(f);
            Variant medium = variants.mediums().get(f);
            if (thumb == null || medium == null) continue;
            String thumbKey = base + "-thumb." + f.extension();
            String mediumKey = base + "-medium." + f.extension();
            afterRollback(() -> storage.deleteQuietly(thumbKey, mediumKey));
            storage.write(thumbKey, thumb.data());
            storage.write(mediumKey, medium.data());
            String[] old = image.setModernKeys(f, thumbKey, mediumKey);
            String[] obsolete = Arrays.stream(old)
                    .filter(k -> k != null && !k.equals(thumbKey) && !k.equals(mediumKey))
                    .toArray(String[]::new);
            afterCommit(() -> storage.deleteQuietly(obsolete));
            added.add(f);
        }
        images.flush();
        return added;
    }

    // ---------- helpers ----------

    private void swapFiles(Image image, ProcessedImage processed, String originalFilename) {
        String[] oldKeys = image.fileKeys().all();
        image.applyFile(storeFiles(processed), originalFilename, processed);
        images.flush();
        afterCommit(() -> storage.deleteQuietly(oldKeys));
    }

    /** Writes the original + variants; on rollback they are cleaned up again. */
    private FileKeys storeFiles(ProcessedImage p) {
        String base = UUID.randomUUID().toString();
        ModernVariants modern = p.modern();
        boolean webp = modern.thumbnails().containsKey(VariantFormat.WEBP) && modern.mediums().containsKey(VariantFormat.WEBP);
        boolean avif = modern.thumbnails().containsKey(VariantFormat.AVIF) && modern.mediums().containsKey(VariantFormat.AVIF);
        FileKeys keys = new FileKeys(
                base + "." + p.type().extension(),
                base + "-thumb." + p.thumbnail().format().extension(),
                base + "-medium." + p.medium().format().extension(),
                webp ? base + "-thumb.webp" : null,
                webp ? base + "-medium.webp" : null,
                avif ? base + "-thumb.avif" : null,
                avif ? base + "-medium.avif" : null);
        afterRollback(() -> storage.deleteQuietly(keys.all()));
        storage.write(keys.original(), p.original());
        storage.write(keys.thumbnail(), p.thumbnail().data());
        storage.write(keys.medium(), p.medium().data());
        if (webp) {
            storage.write(keys.thumbnailWebp(), modern.thumbnails().get(VariantFormat.WEBP).data());
            storage.write(keys.mediumWebp(), modern.mediums().get(VariantFormat.WEBP).data());
        }
        if (avif) {
            storage.write(keys.thumbnailAvif(), modern.thumbnails().get(VariantFormat.AVIF).data());
            storage.write(keys.mediumAvif(), modern.mediums().get(VariantFormat.AVIF).data());
        }
        return keys;
    }

    /** "0198...-abcd.jpg" -> "0198...-abcd" */
    private static String baseOf(String storageKey) {
        int dot = storageKey.lastIndexOf('.');
        return dot > 0 ? storageKey.substring(0, dot) : storageKey;
    }

    private Specification<Image> specification(ImageSearch s) {
        if (s.createdFrom() != null && s.createdTo() != null && s.createdFrom().isAfter(s.createdTo())) {
            throw new BadRequestException("createdFrom must not be after createdTo");
        }
        if (s.takenFrom() != null && s.takenTo() != null && s.takenFrom().isAfter(s.takenTo())) {
            throw new BadRequestException("takenFrom must not be after takenTo");
        }
        return Specification.allOf(
                ImageSpecifications.nameContains(s.search()),
                ImageSpecifications.artistContains(s.artist()),
                ImageSpecifications.cameraContains(s.camera()),
                ImageSpecifications.hasAnyCharacter(s.characterId()),
                ImageSpecifications.withoutCharacter(s.noCharacter()),
                ImageSpecifications.favorite(s.favorite()),
                ImageSpecifications.hasAllTags(TagService.normalizeAll(s.tags())),
                ImageSpecifications.createdFrom(s.createdFrom(), zone),
                ImageSpecifications.createdTo(s.createdTo(), zone),
                ImageSpecifications.takenFrom(s.takenFrom()),
                ImageSpecifications.takenTo(s.takenTo()));
    }

    private Image find(UUID id) {
        return images.findWithDetailsById(id).orElseThrow(() -> new NotFoundException("Image", id));
    }

    private byte[] readBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("No file (or an empty one) was sent");
        }
        checkSize(file.getSize());
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new StorageException("Could not read uploaded file", e);
        }
    }

    /** Maximum allowed size per image (the multipart limit is larger, for zip files). */
    private void checkSize(long size) {
        long max = properties.maxFileSize().toBytes();
        if (size > max) {
            throw new FileTooLargeException("Image is larger than " + properties.maxFileSize().toMegabytes() + " MB");
        }
    }

    private static String filename(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) return null;
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    /**
     * File name for the Content-Disposition header: the original file name; without one,
     * "{@code <name>.<ext>}". A HEIC upload is stored (and served) as JPEG, so its ".heic"
     * becomes ".jpg". Variants get a "-medium"/"-thumbnail" suffix and their own extension.
     */
    static String filename(Image image, ImageSize size, String key) {
        String extension = ImageType.fromContentType(image.getContentType()).map(ImageType::extension)
                .orElse(VariantFormat.fromKey(image.getStorageKey()).extension());
        String original = image.getOriginalFilename();
        if (original == null || original.isBlank()) {
            String name = image.getName() == null ? "" : image.getName().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
            original = (name.isEmpty() ? "image-" + image.getId() : name) + "." + extension;
        } else if (original.toLowerCase(Locale.ROOT).matches(".*\\.(heic|heif)") && !extension.equals("heic")) {
            original = original.substring(0, original.lastIndexOf('.')) + "." + extension;
        }
        if (size == ImageSize.ORIGINAL) {
            return original;
        }
        int dot = original.lastIndexOf('.');
        String base = dot > 0 ? original.substring(0, dot) : original;
        return base + "-" + size.name().toLowerCase(Locale.ROOT) + "." + VariantFormat.fromKey(key).extension();
    }

    /** Full representation of an image (call inside a transaction: characters and tags are lazy). */
    public ImageResponse toResponse(Image i) {
        return new ImageResponse(i.getId(), i.getName(), i.getDescription(), i.getArtist(),
                i.getCharacters().stream()
                        .sorted(Comparator.comparing(Character::getName, String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(Character::getName))
                        .map(CharacterSummary::from)
                        .toList(),
                i.getTags().stream().map(Tag::getName).sorted().toList(),
                i.isFavorite(),
                ImageUrls.original(i),
                ImageUrls.medium(i),
                ImageUrls.thumbnail(i),
                i.getContentType(), i.getFileSize(), i.getOriginalFilename(),
                i.getWidth(), i.getHeight(), i.getDominantColor(), i.getBlurhash(),
                i.getTakenAt(), i.getCameraMake(), i.getCameraModel(),
                i.getCreatedAt(), i.getUpdatedAt());
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private static void afterRollback(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    action.run();
                }
            }
        });
    }
}

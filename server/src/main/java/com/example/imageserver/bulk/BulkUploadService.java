package com.example.imageserver.bulk;

import com.example.imageserver.bulk.BulkUploadDtos.BulkJobResponse;
import com.example.imageserver.bulk.BulkUploadDtos.BulkUploadRequest;
import com.example.imageserver.bulk.BulkUploadDtos.FileResult;
import com.example.imageserver.bulk.BulkUploadDtos.JobStatus;
import com.example.imageserver.character.CharacterService;
import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.common.FileTooLargeException;
import com.example.imageserver.common.NotFoundException;
import com.example.imageserver.common.ServiceBusyException;
import com.example.imageserver.image.DuplicateImageException;
import com.example.imageserver.image.ImageDtos.ImageRequest;
import com.example.imageserver.image.ImageService;
import com.example.imageserver.processing.ImageProperties;
import com.example.imageserver.processing.ImageType;
import com.example.imageserver.storage.StorageException;
import com.example.imageserver.tag.TagService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Bulk upload: extracts a zip file and creates an Image for every image inside it.
 *
 * <p>The zip file is validated up front (valid zip, number of files, characters, tags)
 * so errors are returned immediately as a 400. Processing then happens in the background;
 * progress can be retrieved via {@link #get(UUID)}.</p>
 *
 * <ul>
 *     <li>Each image is its own transaction: one broken file does not make the rest fail.</li>
 *     <li>Directories, hidden files and macOS metadata ({@code __MACOSX}) are ignored.</li>
 *     <li>Other files are skipped; the type is determined by the content, not the extension.</li>
 *     <li>Limits per image, on the number of files and on the total extracted size protect against
 *         "zip bombs". The size declared in the zip is not trusted: reads are bounded.</li>
 * </ul>
 *
 * <p>Progress is kept in memory: it is lost when the server restarts
 * (images that were already processed remain, of course).</p>
 */
@Service
public class BulkUploadService {

    private static final Logger log = LoggerFactory.getLogger(BulkUploadService.class);
    /** Old Windows zips use this encoding for file names instead of UTF-8. */
    private static final Charset LEGACY_ZIP_CHARSET = Charset.forName("Cp437");

    private final ImageService imageService;
    private final CharacterService characterService;
    private final ImageProperties imageProperties;
    private final BulkUploadProperties properties;
    private final ThreadPoolTaskExecutor executor;
    private final Map<UUID, BulkJob> jobs = new ConcurrentHashMap<>();

    public BulkUploadService(ImageService imageService, CharacterService characterService,
                             ImageProperties imageProperties, BulkUploadProperties properties,
                             ThreadPoolTaskExecutor bulkUploadExecutor) {
        this.imageService = imageService;
        this.characterService = characterService;
        this.imageProperties = imageProperties;
        this.properties = properties;
        this.executor = bulkUploadExecutor;
    }

    // ---------- start, get, cancel ----------

    public BulkJobResponse start(MultipartFile zip, BulkUploadRequest request, boolean allowDuplicate) {
        removeOldJobs();
        if (zip == null || zip.isEmpty()) {
            throw new BadRequestException("No zip file (or an empty one) was sent");
        }
        // Validate up front, so we don't find out halfway through that the characters or tags are invalid
        characterService.resolve(request.characterIds());
        TagService.normalizeAll(request.tags());

        // The uploaded file disappears after the request: make our own copy first
        Path tmp;
        try {
            tmp = Files.createTempFile("bulk-upload-", ".zip");
            zip.transferTo(tmp);
        } catch (IOException e) {
            throw new StorageException("Could not save zip file", e);
        }

        BulkJob job;
        Charset charset;
        try {
            charset = detectCharset(tmp);
            job = new BulkJob(zip.getOriginalFilename(), countFiles(tmp, charset));
        } catch (RuntimeException e) {
            deleteQuietly(tmp);
            throw e;
        }

        jobs.put(job.id(), job);
        try {
            executor.execute(() -> run(job, tmp, charset, request, allowDuplicate));
        } catch (TaskRejectedException e) {
            jobs.remove(job.id());
            deleteQuietly(tmp);
            throw new ServiceBusyException("Too many uploads are already queued. Please try again later.");
        }
        log.info("Bulk upload {} started: {} ({} files)", job.id(), zip.getOriginalFilename(), job.snapshot().total());
        return job.snapshot();
    }

    public BulkJobResponse get(UUID id) {
        removeOldJobs();
        return find(id).snapshot();
    }

    /** Stops after the file currently being processed; what has already been processed is kept. */
    public BulkJobResponse cancel(UUID id) {
        BulkJob job = find(id);
        job.cancel();
        return job.snapshot();
    }

    private BulkJob find(UUID id) {
        BulkJob job = jobs.get(id);
        if (job == null) {
            throw new NotFoundException("Bulk upload", id);
        }
        return job;
    }

    private void removeOldJobs() {
        Instant limit = Instant.now().minus(properties.keepFinishedJobs());
        jobs.values().removeIf(job -> job.finished() && job.finishedAt() != null && job.finishedAt().isBefore(limit));
    }

    // ---------- zip validation ----------

    /** UTF-8, or the old Windows encoding if the file names are not valid UTF-8. */
    private static Charset detectCharset(Path zipPath) {
        try (ZipFile zip = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
            Collections.list(zip.entries()); // decodes all names
            return StandardCharsets.UTF_8;
        } catch (IllegalArgumentException e) {
            return LEGACY_ZIP_CHARSET;
        } catch (ZipException e) {
            throw new BadRequestException("The file is not a valid zip file");
        } catch (IOException e) {
            throw new StorageException("Could not read zip file", e);
        }
    }

    private int countFiles(Path zipPath, Charset charset) {
        try (ZipFile zip = new ZipFile(zipPath.toFile(), charset)) {
            long files = Collections.list(zip.entries()).stream().filter(e -> !ignored(e)).count();
            if (files == 0) {
                throw new BadRequestException("The zip file contains no files");
            }
            if (files > properties.maxEntries()) {
                throw new BadRequestException("The zip file contains " + files + " files; the maximum is "
                        + properties.maxEntries() + " per upload");
            }
            return (int) files;
        } catch (IOException e) {
            throw new BadRequestException("The file is not a valid zip file");
        }
    }

    // ---------- processing (background) ----------

    private void run(BulkJob job, Path zipPath, Charset charset, BulkUploadRequest request, boolean allowDuplicate) {
        if (job.finished()) { // already cancelled while it was queued
            deleteQuietly(zipPath);
            return;
        }
        job.started();
        long maxFile = imageProperties.maxFileSize().toBytes();
        long maxTotal = properties.maxTotalUncompressed().toBytes();
        long totalBytes = 0;

        try (ZipFile zip = new ZipFile(zipPath.toFile(), charset)) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (ignored(entry)) {
                    continue;
                }
                if (job.cancelRequested()) {
                    job.finish(JobStatus.CANCELLED, null);
                    log.info("Bulk upload {} cancelled", job.id());
                    return;
                }
                String path = entry.getName();
                job.processing(path);

                if (totalBytes >= maxTotal) {
                    job.add(FileResult.skipped(path, "Skipped: total limit of "
                            + properties.maxTotalUncompressed().toMegabytes() + " MB reached"));
                    continue;
                }
                byte[] bytes;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = in.readNBytes((int) Math.min(maxFile + 1, Integer.MAX_VALUE));
                } catch (ZipException e) {
                    job.add(FileResult.failed(path, "Could not extract file (corrupt?)"));
                    continue;
                }
                totalBytes += bytes.length;
                job.add(processEntry(path, bytes, maxFile, request, allowDuplicate));
            }
            job.finish(JobStatus.COMPLETED, null);
            BulkJobResponse s = job.snapshot();
            log.info("Bulk upload {} finished: {} created, {} duplicates, {} skipped, {} failed",
                    job.id(), s.created(), s.duplicates(), s.skipped(), s.failed());
        } catch (IOException | RuntimeException e) {
            log.error("Bulk upload {} aborted", job.id(), e);
            job.finish(JobStatus.FAILED, "Processing stopped unexpectedly");
        } finally {
            deleteQuietly(zipPath);
        }
    }

    private FileResult processEntry(String path, byte[] bytes, long maxFile, BulkUploadRequest request,
                                    boolean allowDuplicate) {
        if (bytes.length > maxFile) {
            return FileResult.skipped(path, "Larger than " + imageProperties.maxFileSize().toMegabytes() + " MB");
        }
        if (ImageType.detect(bytes).isEmpty()) {
            return FileResult.skipped(path, "Not a supported image (" + ImageType.supported() + ")");
        }
        String filename = basename(path);
        ImageRequest imageRequest = new ImageRequest(nameFromFilename(filename), request.description(),
                request.artist(), request.characterIds(), request.tags());
        try {
            return FileResult.created(path, imageService.storeNewImage(bytes, filename, imageRequest, allowDuplicate));
        } catch (DuplicateImageException e) {
            return FileResult.duplicate(path, e.getExistingImageId());
        } catch (BadRequestException | FileTooLargeException e) {
            return FileResult.failed(path, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Bulk upload: {} could not be processed", path, e);
            return FileResult.failed(path, "Unexpected error while processing");
        }
    }

    // ---------- helpers ----------

    /** Directories, hidden files and macOS metadata don't count. */
    private static boolean ignored(ZipEntry entry) {
        String name = entry.getName();
        String base = basename(name);
        return entry.isDirectory()
                || name.startsWith("__MACOSX/")
                || name.contains("/__MACOSX/")
                || base.isEmpty()
                || base.startsWith(".")
                || base.equalsIgnoreCase("Thumbs.db")
                || base.equalsIgnoreCase("desktop.ini");
    }

    private static String basename(String path) {
        String normalized = path.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }

    /** "IMG_2024-summer_01.jpg" → "IMG 2024-summer 01" */
    static String nameFromFilename(String filename) {
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String name = base.replace('_', ' ').replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) {
            name = "Image";
        }
        return name.length() > 200 ? name.substring(0, 200) : name;
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not delete temporary file {}", path, e);
        }
    }
}

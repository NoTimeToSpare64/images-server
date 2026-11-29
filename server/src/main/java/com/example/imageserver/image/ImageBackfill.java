package com.example.imageserver.image;

import com.example.imageserver.processing.ImageCodecs;
import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * On startup, in the background (the application is available immediately):
 * <ol>
 *     <li>processes images that don't have thumbnails/dimensions/EXIF yet (e.g. uploaded before
 *     these features existed); until then the original is served;</li>
 *     <li>creates the missing WebP/AVIF versions for the formats this server can encode (e.g. for
 *     images uploaded before an encoder was installed); until then the JPEG/PNG version is served.</li>
 * </ol>
 * An image whose versions cannot be created is logged and tried again on the next startup.
 */
@Component
public class ImageBackfill {

    private static final Logger log = LoggerFactory.getLogger(ImageBackfill.class);
    private static final int PROGRESS_EVERY = 25;

    private final ImageRepository images;
    private final ImageService service;
    private final ImageCodecs codecs;

    ImageBackfill(ImageRepository images, ImageService service, ImageCodecs codecs) {
        this.images = images;
        this.service = service;
        this.codecs = codecs;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        Thread.ofVirtual().name("image-backfill").start(() -> {
            try {
                reprocessUnprocessed();
                generateMissingVariants();
            } catch (RuntimeException e) {
                log.error("Backfill stopped unexpectedly", e);
            }
        });
    }

    /** Fully processes images without thumbnails. Returns the number processed. */
    public int reprocessUnprocessed() {
        List<UUID> ids = images.findIdsNeedingProcessing(Pageable.unpaged());
        if (ids.isEmpty()) {
            return 0;
        }
        log.info("(Re)processing {} image(s) in the background", ids.size());
        int ok = 0;
        for (UUID id : ids) {
            try {
                service.reprocess(id);
                ok++;
            } catch (RuntimeException e) {
                log.warn("Could not process image {}: {}", id, e.getMessage());
            }
        }
        log.info("Backfill finished: {} of {} image(s) processed", ok, ids.size());
        return ok;
    }

    /** Creates missing WebP/AVIF versions. Returns the number of images that got at least one. */
    public int generateMissingVariants() {
        Set<VariantFormat> formats = codecs.modernFormats();
        if (formats.isEmpty()) {
            return 0;
        }
        List<UUID> ids = images.findIdsMissingModernVariants(
                formats.contains(VariantFormat.WEBP), formats.contains(VariantFormat.AVIF));
        if (ids.isEmpty()) {
            return 0;
        }
        log.info("Creating {} versions for {} image(s) in the background", formats, ids.size());
        int done = 0;
        int updated = 0;
        int failed = 0;
        for (UUID id : ids) {
            try {
                if (!service.generateMissingVariants(id, formats).isEmpty()) {
                    updated++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("Could not create {} versions for image {}: {}", formats, id, e.getMessage());
            }
            done++;
            if (done % PROGRESS_EVERY == 0 && done < ids.size()) {
                log.info("Modern format backfill: {} of {} image(s) done", done, ids.size());
            }
        }
        log.info("Modern format backfill finished: {} of {} image(s) updated, {} failed", updated, ids.size(), failed);
        return updated;
    }
}

-- V4: optional WebP and AVIF versions of the thumbnail and medium size. NULL = that version does
-- not exist (no encoder available when the image was processed); the JPEG/PNG version is served
-- instead. Missing versions are generated in the background on startup (ImageBackfill).

ALTER TABLE images
    ADD COLUMN thumbnail_webp_key VARCHAR(100) NULL,
    ADD COLUMN medium_webp_key    VARCHAR(100) NULL,
    ADD COLUMN thumbnail_avif_key VARCHAR(100) NULL,
    ADD COLUMN medium_avif_key    VARCHAR(100) NULL;

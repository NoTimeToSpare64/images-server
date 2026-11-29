-- V2: afmetingen, placeholder, EXIF-gegevens, thumbnails, duplicaatdetectie,
-- favorieten en tags.

ALTER TABLE images
    ADD COLUMN width          INT          NULL,
    ADD COLUMN height         INT          NULL,
    ADD COLUMN dominant_color VARCHAR(7)   NULL COMMENT 'Gemiddelde kleur als #rrggbb',
    ADD COLUMN blurhash       VARCHAR(64)  NULL COMMENT 'Blurhash placeholder (https://blurha.sh)',
    ADD COLUMN taken_at       DATETIME(6)  NULL COMMENT 'EXIF DateTimeOriginal (lokale tijd van de camera)',
    ADD COLUMN camera_make    VARCHAR(100) NULL,
    ADD COLUMN camera_model   VARCHAR(100) NULL,
    ADD COLUMN sha256         CHAR(64)     NULL COMMENT 'Hash van het geüploade bestand, voor duplicaatdetectie',
    ADD COLUMN thumbnail_key  VARCHAR(100) NULL,
    ADD COLUMN medium_key     VARCHAR(100) NULL,
    ADD COLUMN favorite       BOOLEAN      NOT NULL DEFAULT FALSE;

CREATE INDEX idx_images_sha256 ON images (sha256);
CREATE INDEX idx_images_taken_at ON images (taken_at);
CREATE INDEX idx_images_favorite ON images (favorite);

-- utf8mb4_0900_ai_ci: unieke namen zijn hoofdletter- en accentongevoelig
CREATE TABLE tags (
    id         BINARY(16)  NOT NULL,
    name       VARCHAR(50) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tags_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE image_tags (
    image_id BINARY(16) NOT NULL,
    tag_id   BINARY(16) NOT NULL,
    PRIMARY KEY (image_id, tag_id),
    KEY idx_image_tags_tag (tag_id),
    CONSTRAINT fk_image_tags_image FOREIGN KEY (image_id) REFERENCES images (id) ON DELETE CASCADE,
    CONSTRAINT fk_image_tags_tag FOREIGN KEY (tag_id) REFERENCES tags (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

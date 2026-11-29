-- V5: categories are replaced by characters. An image can show several characters
-- (many-to-many). Existing categories are not migrated: they are dropped, the images stay
-- (without a character). Also adds the home page slots, chosen by an administrator.

-- Constraint/index names as created in V1
ALTER TABLE images DROP FOREIGN KEY FKbs9q39413hnr6t0k0vy79uj3b;
ALTER TABLE images DROP INDEX FKbs9q39413hnr6t0k0vy79uj3b;
ALTER TABLE images DROP COLUMN category_id;
DROP TABLE categories;

-- utf8mb4_0900_ai_ci: unique names are case- and accent-insensitive
CREATE TABLE characters (
    id               BINARY(16)    NOT NULL,
    name             VARCHAR(100)  NOT NULL,
    description      VARCHAR(2000) NULL,
    profile_image_id BINARY(16)    NULL COMMENT 'Optional profile picture: one of the images',
    created_at       DATETIME(6)   NOT NULL,
    updated_at       DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_characters_name UNIQUE (name),
    KEY idx_characters_profile_image (profile_image_id),
    CONSTRAINT fk_characters_profile_image FOREIGN KEY (profile_image_id) REFERENCES images (id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Other names of a character
CREATE TABLE character_aliases (
    character_id BINARY(16)   NOT NULL,
    alias        VARCHAR(100) NOT NULL,
    PRIMARY KEY (character_id, alias),
    CONSTRAINT fk_character_aliases_character FOREIGN KEY (character_id) REFERENCES characters (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE image_characters (
    image_id     BINARY(16) NOT NULL,
    character_id BINARY(16) NOT NULL,
    PRIMARY KEY (image_id, character_id),
    KEY idx_image_characters_character (character_id),
    CONSTRAINT fk_image_characters_image FOREIGN KEY (image_id) REFERENCES images (id) ON DELETE CASCADE,
    CONSTRAINT fk_image_characters_character FOREIGN KEY (character_id) REFERENCES characters (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Images on the home page, one per slot (e.g. 'intro', 'featured'). NULL = slot is empty.
CREATE TABLE home_slots (
    slot       VARCHAR(50) NOT NULL,
    image_id   BINARY(16)  NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (slot),
    KEY idx_home_slots_image (image_id),
    CONSTRAINT fk_home_slots_image FOREIGN KEY (image_id) REFERENCES images (id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

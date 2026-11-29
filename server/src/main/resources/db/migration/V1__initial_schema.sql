-- V1: het schema zoals Hibernate het eerder automatisch aanmaakte (inclusief
-- de gegenereerde constraint-namen), zodat bestaande databases en nieuwe
-- databases identiek zijn. Bestaande databases slaan deze stap over via
-- baseline-on-migrate (zie application.yml).

CREATE TABLE categories (
    id          BINARY(16)    NOT NULL,
    created_at  DATETIME(6)   NOT NULL,
    description VARCHAR(1000) NULL,
    name        VARCHAR(100)  NOT NULL,
    updated_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT UKt8o6pivur7nn124jehx7cygw5 UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE images (
    id                BINARY(16)    NOT NULL,
    artist            VARCHAR(200)  NULL,
    content_type      VARCHAR(100)  NOT NULL,
    created_at        DATETIME(6)   NOT NULL,
    description       VARCHAR(2000) NULL,
    file_size         BIGINT        NOT NULL,
    name              VARCHAR(200)  NOT NULL,
    original_filename VARCHAR(255)  NULL,
    storage_key       VARCHAR(100)  NOT NULL,
    updated_at        DATETIME(6)   NOT NULL,
    category_id       BINARY(16)    NULL,
    PRIMARY KEY (id),
    CONSTRAINT UK8rdvnrowmxh13jm33vt02qbx0 UNIQUE (storage_key),
    KEY idx_images_name (name),
    KEY idx_images_created_at (created_at),
    KEY FKbs9q39413hnr6t0k0vy79uj3b (category_id),
    CONSTRAINT FKbs9q39413hnr6t0k0vy79uj3b FOREIGN KEY (category_id) REFERENCES categories (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

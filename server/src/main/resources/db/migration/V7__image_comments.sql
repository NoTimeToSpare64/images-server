-- V7: comments on images. Anyone may comment with a name (no account); they are visible right
-- away and an administrator can delete them. Deleting an image deletes its comments.
CREATE TABLE image_comments (
    id          BINARY(16)    NOT NULL,
    image_id    BINARY(16)    NOT NULL,
    author_name VARCHAR(50)   NOT NULL,
    body        VARCHAR(2000) NOT NULL,
    admin       BOOLEAN       NOT NULL COMMENT 'Written by a logged-in administrator',
    created_at  DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_image_comments_image (image_id, created_at),
    CONSTRAINT fk_image_comments_image FOREIGN KEY (image_id) REFERENCES images (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

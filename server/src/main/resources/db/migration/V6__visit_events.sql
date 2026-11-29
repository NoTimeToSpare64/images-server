-- V6: visitor statistics for the admin dashboard. One row per page view or image view.
-- No IP addresses or cookies: a visitor is an anonymous hash of IP + browser + a secret that is
-- replaced every day, so unique visitors can be counted per day but not followed across days.
-- Rows older than app.analytics.retention are deleted automatically.
CREATE TABLE visit_events (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    day           DATE         NOT NULL COMMENT 'Date in app.analytics.time-zone; the visitor hash is per day',
    occurred_at   DATETIME(6)  NOT NULL COMMENT 'UTC',
    type          VARCHAR(10)  NOT NULL COMMENT 'PAGE or IMAGE',
    path          VARCHAR(255) NOT NULL COMMENT 'Page of the SPA, without query string',
    image_id      BINARY(16)   NULL COMMENT 'IMAGE: the image opened in the viewer',
    referrer_host VARCHAR(255) NULL COMMENT 'Site the visitor came from (first page view only)',
    visitor_hash  CHAR(64)     NOT NULL,
    browser       VARCHAR(20)  NOT NULL,
    os            VARCHAR(20)  NOT NULL,
    device        VARCHAR(10)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_visit_events_day (day),
    KEY idx_visit_events_image (image_id),
    CONSTRAINT fk_visit_events_image FOREIGN KEY (image_id) REFERENCES images (id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

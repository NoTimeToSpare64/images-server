-- V3: user accounts. Only administrators exist for now; they may upload, change and
-- delete. Reading the API does not require an account.

CREATE TABLE users (
    id            BINARY(16)   NOT NULL,
    username      VARCHAR(100) NOT NULL,
    password_hash VARCHAR(255) NOT NULL COMMENT 'Spring Security DelegatingPasswordEncoder format, e.g. {bcrypt}...',
    role          VARCHAR(20)  NOT NULL COMMENT 'ADMIN',
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_username UNIQUE (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

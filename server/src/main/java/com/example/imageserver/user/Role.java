package com.example.imageserver.user;

/**
 * Role of a user. Stored as its name in {@code users.role}; Spring Security sees it as
 * the authority {@code ROLE_<name>}. Only {@link #ADMIN} exists for now.
 */
public enum Role {
    /** May upload, change and delete images, characters, home page slots and bulk uploads. */
    ADMIN
}

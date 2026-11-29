package com.example.imageserver.home;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The image slots on the home page. To add a slot, add a constant here: GET /api/home, PUT
 * /api/home/slots/{slot} and the OpenAPI schema pick it up automatically.
 */
public enum HomeSlotName {
    /** The image next to the welcome text. */
    INTRO,
    /** The large image. */
    FEATURED;

    /** Name in URLs, JSON and the database, e.g. "intro". */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<HomeSlotName> fromKey(String key) {
        return Arrays.stream(values()).filter(s -> s.key().equals(key)).findFirst();
    }

    /** "intro, featured" */
    public static String allowed() {
        return Arrays.stream(values()).map(HomeSlotName::key).collect(Collectors.joining(", "));
    }
}

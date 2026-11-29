package com.example.imageserver.home;

import io.swagger.v3.oas.annotations.media.Schema;
import com.example.imageserver.image.ImageDtos.ImageResponse;

import java.util.Map;
import java.util.UUID;

public final class HomeDtos {

    private HomeDtos() {
    }

    /**
     * The home page: the image of every slot, keyed by {@link HomeSlotName#key()} (e.g. "intro").
     * Every slot is always present; its value is null when no image was chosen.
     * The OpenAPI schema of {@code slots} (one nullable property per slot) is generated from
     * {@link HomeSlotName} by {@link HomeOpenApiConfig}.
     */
    public record HomeResponse(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Map<String, ImageResponse> slots
    ) {
    }

    /** Sets (an image id) or clears (null) a slot. */
    public record HomeSlotRequest(UUID imageId) {
    }
}

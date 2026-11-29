package com.example.imageserver.tag;

import io.swagger.v3.oas.annotations.media.Schema;

public record TagResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long imageCount
) {
}

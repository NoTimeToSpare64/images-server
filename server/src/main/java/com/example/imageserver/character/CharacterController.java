package com.example.imageserver.character;

import com.example.imageserver.character.CharacterDtos.CharacterRequest;
import com.example.imageserver.character.CharacterDtos.CharacterResponse;
import com.example.imageserver.common.PageResponse;
import com.example.imageserver.image.ImageDtos.ImageResponse;
import com.example.imageserver.image.ImageDtos.ImageSearch;
import com.example.imageserver.image.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@RequestMapping("/api/characters")
@Tag(name = "Characters")
public class CharacterController {

    private final CharacterService service;
    private final ImageService imageService;

    public CharacterController(CharacterService service, ImageService imageService) {
        this.service = service;
        this.imageService = imageService;
    }

    @GetMapping
    @Operation(summary = "List characters",
            description = "Paginated: page (0-based) and size (max 100). search matches (part of) the name or "
                    + "one of the aliases, case-insensitive. Sort: sort=name,asc (default) | sort=name,desc | "
                    + "sort=createdAt,desc.")
    public PageResponse<CharacterResponse> list(
            @Parameter(description = "Searches the name and the aliases (case-insensitive, contains)")
            @RequestParam(required = false) String search,
            @ParameterObject Pageable pageable) {
        return service.list(search, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a single character")
    public CharacterResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/{id}/images")
    @Operation(summary = "Images showing a character",
            description = "Supports the same search, filter and sort options as GET /api/images "
                    + "(characterId and noCharacter are replaced by this character).")
    public PageResponse<ImageResponse> images(@PathVariable UUID id,
                                              @ParameterObject ImageSearch search,
                                              @ParameterObject Pageable pageable) {
        service.find(id); // 404 if the character does not exist
        return imageService.list(search.withCharacter(id), pageable);
    }

    @PostMapping
    @Operation(summary = "Create a character")
    public ResponseEntity<CharacterResponse> create(@Valid @RequestBody CharacterRequest request) {
        CharacterResponse created = service.create(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a character",
            description = "Replaces everything: omitted aliases mean no aliases, an omitted profileImageId means "
                    + "no profile image.")
    public CharacterResponse update(@PathVariable UUID id, @Valid @RequestBody CharacterRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a character",
            description = "The images showing the character are kept; only their link to it is removed.")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}

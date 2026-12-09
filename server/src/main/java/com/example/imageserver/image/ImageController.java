package com.example.imageserver.image;

import com.example.imageserver.common.PageResponse;
import com.example.imageserver.image.ImageDtos.ImageRequest;
import com.example.imageserver.image.ImageDtos.ImageNeighbors;
import com.example.imageserver.image.ImageDtos.ImageResponse;
import com.example.imageserver.image.ImageDtos.ImageSearch;
import com.example.imageserver.image.ImageService.FileContent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.example.imageserver.processing.ImageProcessor.VariantFormat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/images")
@Tag(name = "Images")
public class ImageController {

    private final ImageService service;

    public ImageController(ImageService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List images",
            description = """
                    Paginated: page (0-based) and size (max 100).
                    Search/filter: search (name), artist, camera, characterId (repeatable; images showing ANY of the given
                    characters), noCharacter=true (images without a character), tags (e.g. tags=sea,evening:
                    all tags must be present), favorite, createdFrom/createdTo (upload) and takenFrom/takenTo (EXIF date taken), yyyy-MM-dd.
                    Sort: sort=name,asc (A-Z) | sort=name,desc (Z-A) | sort=createdAt,desc (newest first, default) | sort=takenAt,desc.
                    Also possible: artist, updatedAt, id. Multiple sort parameters are allowed.""")
    public PageResponse<ImageResponse> list(@ParameterObject ImageSearch search,
                                            @ParameterObject Pageable pageable) {
        return service.list(search, pageable);
    }

    @GetMapping("/random")
    @Operation(summary = "Random image",
            description = "Supports the same filters as the list. With daily=true you get the same image "
                    + "all day (\"image of the day\"). 404 if no image matches the filters.")
    public ImageResponse random(@ParameterObject ImageSearch search,
                                @RequestParam(defaultValue = "false") boolean daily) {
        return service.random(search, daily);
    }

    @GetMapping("/{id}/neighbors")
    @Operation(summary = "Older and newer images",
            description = "The images uploaded just before (older) and just after (newer) this image, closest "
                    + "first: count per side (default 2, max 10). Supports the same filters as the list, "
                    + "so it stays within e.g. a character or a search.")
    public ImageNeighbors neighbors(@PathVariable UUID id, @ParameterObject ImageSearch search,
                                    @RequestParam(defaultValue = "2") int count) {
        return service.neighbors(id, search, count);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Metadata of a single image")
    public ImageResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/{id}/file")
    @Operation(summary = "The image file itself (binary)",
            description = """
                    size=original (default), medium (max 1200px) or thumbnail (max 400px).
                    Prefer the url/mediumUrl/thumbnailUrl from the metadata; they contain a version (v)
                    that allows the browser to cache the file for a long time.

                    Formats: for medium and thumbnail the server picks the smallest format the client accepts
                    (Accept header): AVIF if 'image/avif' is accepted and available, else WebP if 'image/webp' is
                    accepted and available, else the regular JPEG/PNG. The response then has 'Vary: Accept'.
                    format=avif|webp|original overrides this; when the requested version does not exist the
                    regular JPEG/PNG is served (never a 404). The original is always served as stored.

                    download=true: Content-Disposition 'attachment' with the original file name, so the
                    browser saves the file instead of showing it.""")
    public ResponseEntity<Resource> file(@PathVariable UUID id,
                                         @RequestParam(required = false) String size,
                                         @RequestParam(name = "v", required = false) String version,
                                         @Parameter(description = "avif | webp | original (thumbnail/medium only); overrides the Accept header")
                                         @RequestParam(required = false) String format,
                                         @Parameter(description = "true = Content-Disposition: attachment with the original file name")
                                         @RequestParam(defaultValue = "false") boolean download,
                                         // sent by browsers automatically; not a parameter clients should set
                                         @Parameter(hidden = true)
                                         @RequestHeader(name = HttpHeaders.ACCEPT, required = false) String accept) {
        ImageSize imageSize = ImageSize.parse(size);
        RequestedFormat requested = RequestedFormat.parse(format);
        boolean negotiated = imageSize != ImageSize.ORIGINAL && requested == null;
        List<VariantFormat> preferred = requested != null ? requested.formats() : FormatNegotiation.acceptedModernFormats(accept);

        FileContent file = service.loadFile(id, imageSize, preferred);
        // With the correct ?v= the content is immutable and may be cached for a long time.
        CacheControl cache = file.version().equals(version)
                ? CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable()
                : CacheControl.noCache();
        ContentDisposition disposition = (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(file.filename(), StandardCharsets.UTF_8)
                .build();
        var response = ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(cache)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff");
        if (negotiated) {
            // The same URL returns a different format depending on the Accept header
            response.varyBy(HttpHeaders.ACCEPT);
        }
        return response.body(file.resource());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload an image",
            description = """
                    multipart/form-data with a 'file' and the fields name, description, artist, characterIds
                    (multiple 'characterIds' fields or "id1,id2"; at most 50) and tags (multiple 'tags' fields or
                    "sea,evening"). Thumbnails, dimensions and EXIF are determined automatically;
                    the GPS location is removed from the file.
                    An identical file that already exists returns 409 (with existingImageId), unless allowDuplicate=true.""")
    public ResponseEntity<ImageResponse> create(@Valid @ModelAttribute ImageRequest request,
                                                @RequestPart("file") MultipartFile file,
                                                @RequestParam(defaultValue = "false") boolean allowDuplicate) {
        ImageResponse created = service.create(request, file, allowDuplicate);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .replaceQuery(null).path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Update an image's metadata",
            description = "Replaces all metadata, including the tags and characterIds (omitted = none).")
    public ImageResponse update(@PathVariable UUID id, @Valid @RequestBody ImageRequest request) {
        return service.update(id, request);
    }

    @PutMapping(path = "/{id}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Replace the image file")
    public ImageResponse replaceFile(@PathVariable UUID id,
                                     @RequestPart("file") MultipartFile file,
                                     @RequestParam(defaultValue = "false") boolean allowDuplicate) {
        return service.replaceFile(id, file, allowDuplicate);
    }

    @PutMapping("/{id}/favorite")
    @Operation(summary = "Mark as favorite")
    public ImageResponse addFavorite(@PathVariable UUID id) {
        return service.setFavorite(id, true);
    }

    @DeleteMapping("/{id}/favorite")
    @Operation(summary = "Unmark as favorite")
    public ImageResponse removeFavorite(@PathVariable UUID id) {
        return service.setFavorite(id, false);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an image (metadata and files)")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}

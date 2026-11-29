package com.example.imageserver.bulk;

import com.example.imageserver.bulk.BulkUploadDtos.BulkJobResponse;
import com.example.imageserver.bulk.BulkUploadDtos.BulkUploadRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@RequestMapping("/api/images/bulk")
@Tag(name = "Bulk upload")
public class BulkUploadController {

    private final BulkUploadService service;

    public BulkUploadController(BulkUploadService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Start a bulk upload: zip file with images",
            description = """
                    multipart/form-data with a 'file' (zip). Optional: artist, description, characterIds and tags;
                    these apply to all images. The name of each image is taken from its file name.
                    The zip is validated immediately (errors return 400); the images are then processed in the
                    background. Response: 202 with a job; track progress with GET /api/images/bulk/{id}.
                    Identical files are skipped unless allowDuplicate=true.""")
    public ResponseEntity<BulkJobResponse> start(@Valid @ModelAttribute BulkUploadRequest request,
                                                 @RequestPart("file") MultipartFile file,
                                                 @RequestParam(defaultValue = "false") boolean allowDuplicate) {
        BulkJobResponse job = service.start(file, request, allowDuplicate);
        var location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/images/bulk/{id}").buildAndExpand(job.id()).toUri();
        return ResponseEntity.accepted().location(location).body(job);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Progress of a bulk upload",
            description = "Counts, the file currently being processed and all files that were not added. "
                    + "Finished uploads remain available for one hour.")
    public BulkJobResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Cancel a bulk upload",
            description = "Stops after the file currently being processed. Images that were already added are kept.")
    public BulkJobResponse cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}

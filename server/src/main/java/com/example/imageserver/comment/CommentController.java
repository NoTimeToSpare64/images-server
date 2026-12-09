package com.example.imageserver.comment;

import com.example.imageserver.comment.CommentDtos.CommentRequest;
import com.example.imageserver.comment.CommentDtos.CommentResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@Tag(name = "Comments")
public class CommentController {

    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    private final CommentService service;

    public CommentController(CommentService service) {
        this.service = service;
    }

    @GetMapping("/api/images/{id}/comments")
    @Operation(summary = "Comments on an image", description = "Oldest first, at most " + CommentService.MAX_LIST + ".")
    public List<CommentResponse> list(@PathVariable UUID id) {
        return service.list(id);
    }

    @PostMapping("/api/images/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Comment on an image",
            description = "Public (with the CSRF token): visitors give a name, administrators may leave it empty. "
                    + "Visible right away. Visitors are limited per IP address (429 when too fast).")
    public CommentResponse add(@PathVariable UUID id, @Valid @RequestBody CommentRequest request,
                               HttpServletRequest http, Authentication authentication) {
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> ADMIN_AUTHORITY.equals(a.getAuthority()));
        return service.add(id, request,
                new CommentService.Author(http.getRemoteAddr(), admin ? authentication.getName() : null));
    }

    @DeleteMapping("/api/comments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a comment (administrators only)")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}

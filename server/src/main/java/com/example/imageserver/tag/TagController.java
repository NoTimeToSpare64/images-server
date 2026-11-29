package com.example.imageserver.tag;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tags")
@Tag(name = "Tags")
public class TagController {

    private final TagService service;

    public TagController(TagService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Tags with their image count",
            description = "Most used first. Useful for autocomplete (search) and a tag cloud. "
                    + "Tags are created automatically through images and disappear when they are no longer used.")
    public List<TagResponse> list(@RequestParam(required = false) String search,
                                  @RequestParam(defaultValue = "50") int limit) {
        return service.list(search, limit);
    }
}

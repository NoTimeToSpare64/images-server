package com.example.imageserver.home;

import com.example.imageserver.home.HomeDtos.HomeResponse;
import com.example.imageserver.home.HomeDtos.HomeSlotRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/home")
@Tag(name = "Home")
public class HomeController {

    private final HomeService service;

    public HomeController(HomeService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "The home page images",
            description = "Every slot is always present; null when no image was chosen (or the image was deleted).")
    public HomeResponse get() {
        return service.get();
    }

    @PutMapping("/slots/{slot}")
    @Operation(summary = "Choose the image of a home page slot",
            description = "imageId null clears the slot. Unknown slot: 404; unknown image: 400. "
                    + "Returns the whole home page, like GET /api/home.")
    public HomeResponse set(@Parameter(description = "The slot, e.g. intro or featured") @PathVariable String slot,
                            @RequestBody HomeSlotRequest request) {
        return service.set(slot, request.imageId());
    }
}

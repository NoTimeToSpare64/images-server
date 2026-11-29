package com.example.imageserver.home;

import com.example.imageserver.common.BadRequestException;
import com.example.imageserver.common.NotFoundException;
import com.example.imageserver.home.HomeDtos.HomeResponse;
import com.example.imageserver.image.Image;
import com.example.imageserver.image.ImageDtos.ImageResponse;
import com.example.imageserver.image.ImageRepository;
import com.example.imageserver.image.ImageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class HomeService {

    private final HomeSlotRepository slots;
    private final ImageRepository images;
    private final ImageService imageService;

    public HomeService(HomeSlotRepository slots, ImageRepository images, ImageService imageService) {
        this.slots = slots;
        this.images = images;
        this.imageService = imageService;
    }

    public HomeResponse get() {
        Map<HomeSlotName, ImageResponse> result = new EnumMap<>(HomeSlotName.class);
        for (HomeSlot slot : slots.findAllWithImage()) {
            HomeSlotName.fromKey(slot.getSlot()).ifPresent(name -> {
                if (slot.getImage() != null) {
                    result.put(name, imageService.toResponse(slot.getImage()));
                }
            });
        }
        // every slot, in enum order; null when empty
        Map<String, ImageResponse> body = new LinkedHashMap<>();
        for (HomeSlotName name : HomeSlotName.values()) {
            body.put(name.key(), result.get(name));
        }
        return new HomeResponse(body);
    }

    /**
     * Sets the image of a slot, or clears it when {@code imageId} is null.
     *
     * @throws NotFoundException   for an unknown slot (404)
     * @throws BadRequestException for an unknown image (400)
     */
    @Transactional
    public HomeResponse set(String slotKey, UUID imageId) {
        HomeSlotName name = HomeSlotName.fromKey(slotKey).orElseThrow(() -> new NotFoundException(
                "Unknown home slot '" + slotKey + "'. Allowed: " + HomeSlotName.allowed()));
        Image image = imageId == null ? null : images.findById(imageId)
                .orElseThrow(() -> new BadRequestException("Image with id " + imageId + " does not exist"));
        HomeSlot slot = slots.findById(name.key()).orElseGet(() -> new HomeSlot(name));
        slot.setImage(image);
        slots.saveAndFlush(slot);
        return get();
    }
}

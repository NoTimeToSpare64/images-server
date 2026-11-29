package com.example.imageserver.image;

import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.List;

/**
 * Content negotiation for the thumbnail and medium size, based on the Accept header that browsers
 * send for images (e.g. {@code image/avif,image/webp,image/apng,image/*,*}{@code /*;q=0.8}).
 */
final class FormatNegotiation {

    /** Most preferred first: AVIF is the smallest, then WebP. */
    private static final List<VariantFormat> PREFERENCE = List.of(VariantFormat.AVIF, VariantFormat.WEBP);

    private FormatNegotiation() {
    }

    /**
     * The modern formats the client explicitly accepts, most preferred first. Wildcards
     * ({@code image/*}, {@code *}{@code /*}) do not count: clients that do not name a format
     * (curl, old browsers) get JPEG/PNG. A format with q=0 is refused.
     */
    static List<VariantFormat> acceptedModernFormats(String accept) {
        if (accept == null || accept.isBlank()) {
            return List.of();
        }
        List<MediaType> types;
        try {
            types = MediaType.parseMediaTypes(accept);
        } catch (InvalidMediaTypeException e) {
            return List.of();
        }
        List<VariantFormat> result = new ArrayList<>();
        for (VariantFormat format : PREFERENCE) {
            MediaType wanted = MediaType.parseMediaType(format.contentType());
            boolean accepted = types.stream().anyMatch(t -> !t.isWildcardType() && !t.isWildcardSubtype()
                    && t.getType().equalsIgnoreCase(wanted.getType())
                    && t.getSubtype().equalsIgnoreCase(wanted.getSubtype())
                    && t.getQualityValue() > 0);
            if (accepted) {
                result.add(format);
            }
        }
        return result;
    }
}

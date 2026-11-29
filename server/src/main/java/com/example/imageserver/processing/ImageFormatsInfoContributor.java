package com.example.imageserver.processing;

import com.example.imageserver.processing.ImageProcessor.VariantFormat;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Adds {@code "imageFormats": {"webp": true, "avif": false, "heic": true}} to GET /actuator/info. */
@Component
class ImageFormatsInfoContributor implements InfoContributor {

    private final ImageCodecs codecs;

    ImageFormatsInfoContributor(ImageCodecs codecs) {
        this.codecs = codecs;
    }

    @Override
    public void contribute(Info.Builder builder) {
        Map<String, Boolean> formats = new LinkedHashMap<>();
        formats.put("webp", codecs.canEncode(VariantFormat.WEBP));
        formats.put("avif", codecs.canEncode(VariantFormat.AVIF));
        formats.put("heic", codecs.canDecodeHeic());
        builder.withDetail("imageFormats", formats);
    }
}

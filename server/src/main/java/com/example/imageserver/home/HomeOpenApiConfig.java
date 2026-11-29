package com.example.imageserver.home;

import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Documents {@code HomeResponse.slots} as an object with one required, nullable property per
 * {@link HomeSlotName} (instead of a generic map), and the allowed values of the {@code {slot}} path
 * parameter, so generated clients know the slot names.
 */
@Configuration
class HomeOpenApiConfig {

    static final String SLOTS_SCHEMA = "HomeSlots";
    private static final String IMAGE_RESPONSE_REF = "#/components/schemas/ImageResponse";

    @Bean
    OpenApiCustomizer homeSlotsSchema() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            Schema<?> home = openApi.getComponents().getSchemas().get("HomeResponse");
            if (home == null || home.getProperties() == null) {
                return;
            }
            Schema<Object> slots = new JsonSchema();
            slots.types(Set.of("object"));
            slots.description("The image of every home page slot; null when no image was chosen.");
            for (HomeSlotName slot : HomeSlotName.values()) {
                Schema<Object> image = new JsonSchema();
                image.$ref(IMAGE_RESPONSE_REF);
                Schema<Object> none = new JsonSchema();
                none.types(Set.of("null"));
                Schema<Object> property = new JsonSchema();
                property.anyOf(List.of(image, none));
                slots.addProperty(slot.key(), property);
            }
            slots.required(Arrays.stream(HomeSlotName.values()).map(HomeSlotName::key).toList());
            slots.additionalProperties(false);
            openApi.getComponents().addSchemas(SLOTS_SCHEMA, slots);

            Schema<Object> ref = new JsonSchema();
            ref.$ref("#/components/schemas/" + SLOTS_SCHEMA);
            home.getProperties().put("slots", ref);

            // The allowed values of the {slot} path parameter
            var path = openApi.getPaths() == null ? null : openApi.getPaths().get("/api/home/slots/{slot}");
            if (path != null && path.getPut() != null && path.getPut().getParameters() != null) {
                path.getPut().getParameters().stream()
                        .filter(p -> "slot".equals(p.getName()))
                        .forEach(p -> {
                            Schema<Object> values = new JsonSchema();
                            values.types(Set.of("string"));
                            values.setEnum(Arrays.stream(HomeSlotName.values()).map(HomeSlotName::key)
                                    .map(Object.class::cast).toList());
                            p.setSchema(values);
                        });
            }
        };
    }
}

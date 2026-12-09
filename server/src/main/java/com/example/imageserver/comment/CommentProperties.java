package com.example.imageserver.comment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Comments on images.
 *
 * @param maxPerMinute per IP address; more get 429 Too Many Requests (administrators are not limited)
 * @param maxPerHour   per IP address
 */
@ConfigurationProperties("app.comments")
public record CommentProperties(@DefaultValue("3") int maxPerMinute, @DefaultValue("20") int maxPerHour) {
}

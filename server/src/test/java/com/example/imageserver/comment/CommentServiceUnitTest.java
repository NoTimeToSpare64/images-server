package com.example.imageserver.comment;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CommentServiceUnitTest {

    @Test
    void normalizesNamesAndTexts() {
        assertThat(CommentService.normalizeName("  Anna \n  B  ")).isEqualTo("Anna B");
        assertThat(CommentService.normalizeName(null)).isEmpty();
        assertThat(CommentService.normalizeText("  Hi  \r\n\r\n\r\n\r\nthere \n")).isEqualTo("Hi\n\nthere");
        assertThat(CommentService.normalizeText("x".repeat(2100))).hasSize(2000);
    }
}

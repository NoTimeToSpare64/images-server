package com.example.imageserver;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base class for API tests: a single Spring context and a single MySQL container (Testcontainers)
 * shared by all test classes. The database (except the users table) and storage directory are
 * emptied before each test.
 *
 * <p>{@link #mvc} sends every request as a logged-in administrator with a valid CSRF token, so the
 * functional tests do not have to deal with security. {@link #anonymousMvc} goes through the
 * security filters without any credentials (see SecurityTest).</p>
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
public abstract class AbstractApiTest {

    /** Fixed directory for all test classes, so the Spring context can be shared. */
    protected static final Path STORAGE;

    static {
        try {
            STORAGE = Files.createTempDirectory("image-server-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location", STORAGE::toString);
        registry.add("app.security.admin.username", () -> ADMIN_USERNAME);
        registry.add("app.security.admin.password", () -> ADMIN_PASSWORD);
    }

    /** The administrator created on startup by AdminBootstrap. */
    protected static final String ADMIN_USERNAME = "admin";
    protected static final String ADMIN_PASSWORD = "test-admin-password";

    @Autowired
    protected WebApplicationContext context;

    /** Every request as an administrator, with a CSRF token. */
    protected MockMvc mvc;

    /** No credentials, no CSRF token: requests are exactly as sent. */
    protected MockMvc anonymousMvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @BeforeEach
    void setUpMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .defaultRequest(get("/").with(user(ADMIN_USERNAME).roles("ADMIN")).with(xsrf()))
                .build();
        anonymousMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @BeforeEach
    void clean() throws IOException {
        // The users table is left alone: it holds the admin created on startup.
        jdbc.update("delete from visit_events");
        jdbc.update("delete from image_comments");
        jdbc.update("delete from image_tags");
        jdbc.update("delete from tags");
        jdbc.update("delete from image_characters");
        jdbc.update("delete from home_slots");
        jdbc.update("delete from images");
        jdbc.update("delete from characters"); // character_aliases cascade
        for (Path p : allStoredFiles()) {
            Files.delete(p);
        }
    }

    /**
     * A valid CSRF token the way the SPA sends it: the same value in the XSRF-TOKEN cookie and the
     * X-XSRF-TOKEN header. (Spring Security's own {@code csrf()} test helper is not used: it swaps
     * the token repository of the shared filter chain for a session-based one, which would break
     * the cookie-based tests in SecurityTest.)
     */
    protected static RequestPostProcessor xsrf() {
        return request -> {
            String token = UUID.randomUUID().toString();
            Cookie[] existing = request.getCookies() == null ? new Cookie[0] : request.getCookies();
            Cookie[] cookies = Arrays.copyOf(existing, existing.length + 1);
            cookies[existing.length] = new Cookie("XSRF-TOKEN", token);
            request.setCookies(cookies);
            request.addHeader("X-XSRF-TOKEN", token);
            return request;
        };
    }

    /**
     * The stored originals and their JPEG/PNG versions. The optional WebP/AVIF versions are left out,
     * since whether they exist depends on the encoders installed on the machine running the tests.
     */
    protected static List<Path> storedFiles() throws IOException {
        return allStoredFiles().stream()
                .filter(p -> !p.getFileName().toString().matches(".*-(thumb|medium)\\.(webp|avif)"))
                .toList();
    }

    /** Every stored file, including the WebP/AVIF versions. */
    protected static List<Path> allStoredFiles() throws IOException {
        try (Stream<Path> files = Files.list(STORAGE)) {
            return files.toList();
        }
    }

    protected String createCharacter(String name) throws Exception {
        MvcResult res = mvc.perform(post("/api/characters").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\"}".formatted(name)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn();
        return idOf(res);
    }

    protected String upload(String name, byte[] bytes, String... params) throws Exception {
        var req = multipart("/api/images")
                .file(new MockMultipartFile("file", name + ".img", "application/octet-stream", bytes))
                .param("name", name);
        for (int i = 0; i + 1 < params.length; i += 2) {
            req.param(params[i], params[i + 1]);
        }
        return idOf(mvc.perform(req).andExpect(status().isCreated()).andReturn());
    }

    protected static String idOf(MvcResult res) throws Exception {
        Matcher m = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(res.getResponse().getContentAsString());
        assertThat(m.find()).isTrue();
        String id = m.group(1);
        assertThat(UUID.fromString(id).version()).as("UUIDv7").isEqualTo(7);
        return id;
    }
}

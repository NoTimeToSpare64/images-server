package com.example.imageserver;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityTest extends AbstractApiTest {

    private static final String UNAUTHORIZED = "Log in as an administrator to do this.";
    private static final String FORBIDDEN = "Only administrators can do this.";
    private static final String CSRF = "Invalid or missing CSRF token. Reload the page and try again.";

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void anonymousCanRead() throws Exception {
        String cat = createCharacter("nature");
        String img = upload("sunset", TestImages.png(), "characterIds", cat);

        anonymousMvc.perform(get("/api/images")).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/images/{id}", img)).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/images/{id}/file", img)).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/images/random")).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/characters")).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/characters/{id}", cat)).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/characters/{id}/images", cat)).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/tags")).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/home")).andExpect(status().isOk());
        anonymousMvc.perform(get("/api/images/{id}", java.util.UUID.randomUUID())).andExpect(status().isNotFound());
        anonymousMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("basicAuth")));
    }

    @Test
    void anonymousCannotWrite() throws Exception {
        String cat = createCharacter("nature");
        String img = upload("sunset", TestImages.png());

        expectUnauthorized(anonymousMvc.perform(post("/api/characters").with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}")));
        // Without a CSRF token too: "log in" is more useful than a CSRF error for anonymous visitors
        expectUnauthorized(anonymousMvc.perform(post("/api/characters")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}")));
        expectUnauthorized(anonymousMvc.perform(put("/api/characters/{id}", cat).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"y\"}")));
        expectUnauthorized(anonymousMvc.perform(delete("/api/characters/{id}", cat).with(xsrf())));
        expectUnauthorized(anonymousMvc.perform(delete("/api/images/{id}", img).with(xsrf())));
        expectUnauthorized(anonymousMvc.perform(put("/api/home/slots/intro").with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"imageId\":\"" + img + "\"}")));
        expectUnauthorized(anonymousMvc.perform(put("/api/images/{id}/favorite", img).with(xsrf())));
        expectUnauthorized(anonymousMvc.perform(multipart("/api/images").with(xsrf())
                .file(new MockMultipartFile("file", "a.png", "image/png", TestImages.png())).param("name", "a")));
        expectUnauthorized(anonymousMvc.perform(multipart("/api/images/bulk").with(xsrf())
                .file(new MockMultipartFile("file", "a.zip", "application/zip", new byte[]{1}))));

        // Nothing was changed
        mvc.perform(get("/api/characters/{id}", cat)).andExpect(jsonPath("$.name").value("nature"));
        mvc.perform(get("/api/home")).andExpect(jsonPath("$.slots.intro").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/images/{id}", img)).andExpect(status().isOk());
    }

    @Test
    void bulkProgressRequiresAdmin() throws Exception {
        String id = java.util.UUID.randomUUID().toString();
        expectUnauthorized(anonymousMvc.perform(get("/api/images/bulk/{id}", id)));
        mvc.perform(get("/api/images/bulk/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void nonAdminIsForbidden() throws Exception {
        anonymousMvc.perform(post("/api/characters").with(user("viewer").roles("USER")).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value(FORBIDDEN));
        anonymousMvc.perform(get("/api/images/bulk/{id}", java.util.UUID.randomUUID()).with(user("viewer").roles("USER")))
                .andExpect(status().isForbidden());
        anonymousMvc.perform(put("/api/home/slots/intro").with(user("viewer").roles("USER")).with(xsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"imageId\":null}"))
                .andExpect(status().isForbidden());
        anonymousMvc.perform(get("/api/home").with(user("viewer").roles("USER"))).andExpect(status().isOk());
        // Reading is fine
        anonymousMvc.perform(get("/api/characters").with(user("viewer").roles("USER"))).andExpect(status().isOk());
    }

    @Test
    void sessionLoginFlow() throws Exception {
        // 1. Anonymous status; the SPA gets its CSRF cookie here
        var meResult = anonymousMvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.username").value(nullValue()))
                .andExpect(jsonPath("$.admin").value(false))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
                .andReturn();
        Cookie xsrf = meResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf.getValue()).isNotBlank();
        String token = xsrf.getValue();

        MockHttpSession session = new MockHttpSession();
        String sessionIdBefore = session.getId();

        // 2. Login without CSRF token: rejected
        anonymousMvc.perform(post("/api/auth/login").with(browserSession(session))
                        .contentType(MediaType.APPLICATION_JSON).content(credentials(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(CSRF));

        // 3. Wrong password
        anonymousMvc.perform(post("/api/auth/login").with(browserSession(session)).cookie(xsrf).header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON).content(credentials(ADMIN_USERNAME, "wrong")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("WWW-Authenticate"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Login failed"))
                .andExpect(jsonPath("$.detail").value("Invalid username or password."));

        // 4. Validation
        anonymousMvc.perform(post("/api/auth/login").with(browserSession(session)).cookie(xsrf).header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON).content(credentials("", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.username").exists())
                .andExpect(jsonPath("$.errors.password").exists());

        // 5. Correct login: session established with a new id (session fixation protection)
        anonymousMvc.perform(post("/api/auth/login").with(browserSession(session)).cookie(xsrf).header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON).content(credentials(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value(ADMIN_USERNAME))
                .andExpect(jsonPath("$.admin").value(true));
        assertThat(session.getId()).isNotEqualTo(sessionIdBefore);

        anonymousMvc.perform(get("/api/auth/me").with(browserSession(session)))
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value(ADMIN_USERNAME))
                .andExpect(jsonPath("$.admin").value(true));

        // 6. Write with session + CSRF token
        anonymousMvc.perform(post("/api/characters").with(browserSession(session)).cookie(xsrf).header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"nature\"}"))
                .andExpect(status().isCreated());

        // 7. Write with session but without CSRF token
        anonymousMvc.perform(post("/api/characters").with(browserSession(session))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"other\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value(CSRF));
        // Wrong token
        anonymousMvc.perform(post("/api/characters").with(browserSession(session)).cookie(xsrf).header("X-XSRF-TOKEN", "nope")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"other\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(CSRF));

        // 8. Logout
        anonymousMvc.perform(post("/api/auth/logout").with(browserSession(session)).cookie(xsrf).header("X-XSRF-TOKEN", token))
                .andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();

        // 9. After logout: anonymous again
        expectUnauthorized(anonymousMvc.perform(post("/api/characters").with(browserSession(session)).cookie(xsrf)
                .header("X-XSRF-TOKEN", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"other\"}")));
        anonymousMvc.perform(get("/api/auth/me").with(browserSession(session)))
                .andExpect(jsonPath("$.authenticated").value(false));
    }

    @Test
    void logoutWorksWhenNotLoggedIn() throws Exception {
        anonymousMvc.perform(post("/api/auth/logout").with(xsrf())).andExpect(status().isNoContent());
    }

    @Test
    void basicAuthCanWriteWithoutCsrf() throws Exception {
        anonymousMvc.perform(post("/api/characters").with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"nature\"}"))
                .andExpect(status().isCreated());
        anonymousMvc.perform(get("/api/auth/me").with(httpBasic(ADMIN_USERNAME, ADMIN_PASSWORD)))
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.admin").value(true));
    }

    @Test
    void basicAuthWithWrongPasswordIsUnauthorized() throws Exception {
        expectUnauthorized(anonymousMvc.perform(post("/api/characters").with(httpBasic(ADMIN_USERNAME, "wrong"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"nature\"}")));
        expectUnauthorized(anonymousMvc.perform(post("/api/characters").with(httpBasic("nobody", "wrong"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"nature\"}")));
    }

    @Test
    void unknownPathsAreDenied() throws Exception {
        expectUnauthorized(anonymousMvc.perform(get("/actuator")));
    }

    @Test
    void adminIsCreatedOnStartup() {
        Map<String, Object> row = jdbc.queryForMap(
                "select role, password_hash from users where username = ?", ADMIN_USERNAME);
        assertThat(row.get("role")).isEqualTo("ADMIN");
        String hash = (String) row.get("password_hash");
        assertThat(hash).startsWith("{bcrypt}");
        assertThat(passwordEncoder.matches(ADMIN_PASSWORD, hash)).isTrue();
    }

    private static void expectUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("WWW-Authenticate"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value(UNAUTHORIZED));
    }

    /**
     * Sends the session like a browser does: as the requested session id (from the JSESSIONID
     * cookie). Spring Security only rotates the session id on login for a requested, valid session.
     */
    private static RequestPostProcessor browserSession(MockHttpSession session) {
        return request -> {
            request.setSession(session);
            request.setRequestedSessionId(session.getId());
            request.setRequestedSessionIdValid(!session.isInvalid());
            return request;
        };
    }

    private static String credentials(String username, String password) {
        return "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password);
    }
}

package com.myday.journal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.myday.account.Account;
import com.myday.account.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The /api/journal endpoints, end to end (a real Spring app with an in-memory database). */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:journaltest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
@AutoConfigureMockMvc
class JournalApiTest {

    private static final String ANA = "ana@journal.dev";
    private static final String BUDI = "budi@journal.dev";
    /** The smallest valid PNG (1 x 1 pixel). */
    private static final byte[] PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    @Autowired MockMvc mvc;
    @Autowired AccountRepository accounts;
    @Autowired JournalEntryRepository entries;
    @Autowired JournalImageRepository images;

    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        images.deleteAll();
        entries.deleteAll();
        for (String email : new String[]{ANA, BUDI}) {
            accounts.findByEmail(email).orElseGet(() -> accounts.save(new Account(email, "Test", "x")));
        }
    }

    private ResultActions send(String email, String method, String url, Object body) throws Exception {
        var req = switch (method) {
            case "POST" -> post(url);
            case "PUT" -> put(url);
            case "DELETE" -> delete(url);
            default -> get(url);
        };
        req = req.with(user(email));
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(req);
    }

    private JsonNode read(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private long upload(String email, byte[] data) throws Exception {
        var file = new MockMultipartFile("file", "photo.png", "image/png", data);
        return read(mvc.perform(multipart("/api/journal/images").file(file).with(user(email)))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private Map<String, Object> page(String title, List<Map<String, Object>> items) {
        return Map.of("date", "2026-12-14", "title", title, "body", "Hari ini aku belajar 3 jam!\nSeneng banget.",
                "paper", "grid", "items", items);
    }

    private static Map<String, Object> sticker(String key) {
        return Map.of("type", "sticker", "key", key, "x", 0.5, "y", 0.4, "w", 0.25, "r", -8);
    }

    private static Map<String, Object> photo(long id) {
        return Map.of("type", "photo", "imageId", id, "x", 0.3, "y", 0.2, "w", 0.4, "r", 3);
    }

    @Test
    void writesReadsAndListsOwnPagesOnly() throws Exception {
        JsonNode p = read(send(ANA, "POST", "/api/journal", page("Hari produktif", List.of(sticker("cat-read"))))
                .andExpect(status().isCreated()));
        long id = p.get("id").asLong();
        assertEquals("cat-read", p.get("items").get(0).get("key").asText());

        send(ANA, "GET", "/api/journal", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].title").value("Hari produktif"))
                .andExpect(jsonPath("$[0].stickers[0]").value("cat-read"));

        // Budi sees nothing and cannot open, change or delete Ana's page.
        send(BUDI, "GET", "/api/journal", null).andExpect(jsonPath("$.length()").value(0));
        send(BUDI, "GET", "/api/journal/" + id, null).andExpect(status().isNotFound());
        send(BUDI, "PUT", "/api/journal/" + id, page("hack", List.of())).andExpect(status().isNotFound());
        send(BUDI, "DELETE", "/api/journal/" + id, null).andExpect(status().isNotFound());
        send(ANA, "GET", "/api/journal/" + id, null).andExpect(jsonPath("$.title").value("Hari produktif"));
    }

    @Test
    void numbersAreKeptInsideThePage() throws Exception {
        var wild = Map.<String, Object>of("type", "sticker", "key", "star", "x", 9, "y", -3, "w", 50, "r", 900);
        JsonNode item = read(send(ANA, "POST", "/api/journal", page("x", List.of(wild)))).get("items").get(0);
        assertEquals(1.0, item.get("x").asDouble());
        assertEquals(0.0, item.get("y").asDouble());
        assertEquals(1.0, item.get("w").asDouble());
        assertEquals(180.0, item.get("r").asDouble());
        send(ANA, "POST", "/api/journal", page("x", List.of(sticker("<script>")))).andExpect(status().isBadRequest());
    }

    @Test
    void photosBelongToOnePersonAndOnePage() throws Exception {
        long img = upload(ANA, PNG);
        byte[] back = mvc.perform(get("/api/journal/images/" + img).with(user(ANA)))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(PNG, back);
        mvc.perform(get("/api/journal/images/" + img).with(user(BUDI))).andExpect(status().isNotFound());
        // A browser copy may be reused by the owner only; anyone else is checked (and refused) first.
        String etag = mvc.perform(get("/api/journal/images/" + img).with(user(ANA)))
                .andExpect(header().string("Cache-Control", "no-cache, private"))
                .andReturn().getResponse().getHeader("ETag");
        mvc.perform(get("/api/journal/images/" + img).with(user(ANA)).header("If-None-Match", etag))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/journal/images/" + img).with(user(BUDI)).header("If-None-Match", etag))
                .andExpect(status().isNotFound());

        // Budi cannot put Ana's photo on his page.
        send(BUDI, "POST", "/api/journal", page("b", List.of(photo(img)))).andExpect(status().isBadRequest());

        long page = read(send(ANA, "POST", "/api/journal", page("a", List.of(photo(img))))
                .andExpect(status().isCreated())).get("id").asLong();
        assertEquals(page, images.findById(img).orElseThrow().getEntryId());
        send(ANA, "GET", "/api/journal", null).andExpect(jsonPath("$[0].photoId").value(img));

        // The same photo cannot be reused on a second page.
        send(ANA, "POST", "/api/journal", page("again", List.of(photo(img)))).andExpect(status().isBadRequest());

        // Taking the photo off the page deletes it.
        send(ANA, "PUT", "/api/journal/" + page, page("a", List.of(sticker("star")))).andExpect(status().isOk());
        assertEquals(0, images.count());

        // Deleting a page deletes its photos.
        long img2 = upload(ANA, PNG);
        send(ANA, "PUT", "/api/journal/" + page, page("a", List.of(photo(img2)))).andExpect(status().isOk());
        send(ANA, "DELETE", "/api/journal/" + page, null).andExpect(status().isNoContent());
        assertEquals(0, images.count());
    }

    @Test
    void onlyRealPhotosAreAccepted() throws Exception {
        var html = new MockMultipartFile("file", "x.png", "image/png", "<html><script>alert(1)</script>".getBytes());
        mvc.perform(multipart("/api/journal/images").file(html).with(user(ANA))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please choose a JPEG, PNG or WebP photo."));
        var svg = new MockMultipartFile("file", "x.svg", "image/svg+xml", "<svg onload=alert(1)>".getBytes());
        mvc.perform(multipart("/api/journal/images").file(svg).with(user(ANA))).andExpect(status().isBadRequest());
    }

    @Test
    void needsLogin() throws Exception {
        mvc.perform(get("/api/journal")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/journal/images/1")).andExpect(status().isUnauthorized());
    }
}

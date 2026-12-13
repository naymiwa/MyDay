package com.myday.ml;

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
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The /api/categorize endpoints, end to end (a real Spring app with an in-memory database). */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:categorytest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
@AutoConfigureMockMvc
class CategoryApiTest {

    private static final String ANA = "ana@test.dev";
    private static final String BUDI = "budi@test.dev";

    @Autowired MockMvc mvc;
    @Autowired AccountRepository accounts;
    @Autowired CategoryFeedbackRepository feedback;

    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        feedback.deleteAll();
        for (String email : new String[]{ANA, BUDI}) {
            accounts.findByEmail(email).orElseGet(() -> accounts.save(new Account(email, "Test", "x")));
        }
    }

    private JsonNode categorize(String email, String title) throws Exception {
        String body = mvc.perform(post("/api/categorize").with(user(email))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("title", title))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private void teach(String email, String title, String cat) throws Exception {
        mvc.perform(post("/api/categorize/feedback").with(user(email)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\",\"cat\":\"" + cat + "\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void needsLogin() throws Exception {
        mvc.perform(post("/api/categorize").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Gym\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Please log in."));
    }

    @Test
    void suggestsACategoryWithPercentages() throws Exception {
        JsonNode r = categorize(ANA, "Rapat kelompok PBO");
        assertEquals("kuliah", r.get("cat").asText());
        assertTrue(r.get("suggest").asBoolean());
        assertTrue(r.get("confidence").asDouble() > 0.65);
        assertEquals(5, r.get("scores").size());
        assertEquals("kuliah", r.get("scores").get(0).get("cat").asText());
        assertFalse(r.get("personalized").asBoolean());
    }

    @Test
    void rejectsBlankTitlesAndUnknownCategories() throws Exception {
        mvc.perform(post("/api/categorize").with(user(ANA)).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please enter an activity name."));
        mvc.perform(post("/api/categorize/feedback").with(user(ANA)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Gym\",\"cat\":\"bogus\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Unknown category."));
        mvc.perform(post("/api/categorize/feedback").with(user(ANA)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Gym\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void correctionsTeachOnlyThePersonWhoMadeThem() throws Exception {
        JsonNode before = categorize(ANA, "Rapat Jelantara");
        assertFalse(before.get("personalized").asBoolean());

        teach(ANA, "Jelantara", "kuliah");
        teach(ANA, "Ngerjain Jelantara", "kuliah");
        teach(ANA, "Rapat Jelantara", "kuliah");

        JsonNode anaAfter = categorize(ANA, "Rapat Jelantara");
        assertEquals("kuliah", anaAfter.get("cat").asText());
        assertTrue(anaAfter.get("personalized").asBoolean());
        assertTrue(anaAfter.get("confidence").asDouble() > before.get("confidence").asDouble());

        JsonNode budi = categorize(BUDI, "Rapat Jelantara");
        assertFalse(budi.get("personalized").asBoolean());
        assertEquals(before.get("confidence").asDouble(), budi.get("confidence").asDouble(), 1e-12);
    }

    @Test
    void aNewCorrectionReplacesTheOldOneForTheSameTitle() throws Exception {
        Long ana = accounts.findByEmail(ANA).orElseThrow().getId();
        teach(ANA, "Jelantara", "kuliah");
        teach(ANA, "jelantara!", "kerja");
        var saved = feedback.findTop300ByOwnerIdOrderByIdDesc(ana);
        assertEquals(1, saved.size());
        assertEquals("kerja", saved.get(0).getCat());
    }
}

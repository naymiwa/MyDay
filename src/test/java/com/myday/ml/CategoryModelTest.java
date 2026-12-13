package com.myday.ml;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the Java classifier against the Python one. parity_cases.json is written by ml/train.py:
 * for many titles (and for pretend users with corrections) it holds the probabilities that
 * scikit-learn gives. Java must give the same numbers.
 */
class CategoryModelTest {

    private static CategoryModel model;
    private static JsonNode parity;

    @BeforeAll
    static void load() throws Exception {
        model = CategoryModel.loadDefault();
        try (InputStream in = CategoryModelTest.class.getResourceAsStream("/ml/parity_cases.json")) {
            parity = new ObjectMapper().readTree(in);
        }
    }

    private static double probOf(CategoryModel.Prediction p, String cat) {
        return p.scores().stream().filter(s -> s.cat().equals(cat)).findFirst().orElseThrow().p();
    }

    private static void assertSameAsPython(CategoryModel.Prediction got, JsonNode expected) {
        String title = expected.get("title").asText();
        for (int c = 0; c < model.classes().size(); c++) {
            String cat = model.classes().get(c);
            assertEquals(expected.get("probs").get(c).asDouble(), probOf(got, cat), 1e-9,
                    "probability of " + cat + " for \"" + title + "\"");
        }
        assertEquals(expected.get("known").asInt(), got.knownFeatures(), "known features for \"" + title + "\"");
    }

    @Test
    void sharedModelGivesTheSameAnswersAsPython() {
        assertTrue(parity.get("global").size() > 20);
        for (JsonNode c : parity.get("global")) {
            assertSameAsPython(model.predict(c.get("title").asText()), c);
        }
    }

    @Test
    void userCorrectionsGiveTheSameAnswersAsPython() {
        assertTrue(parity.get("overlays").size() >= 3);
        for (JsonNode scenario : parity.get("overlays")) {
            List<CategoryModel.Example> examples = new ArrayList<>();
            for (JsonNode e : scenario.get("examples")) {
                examples.add(new CategoryModel.Example(e.get("title").asText(), e.get("cat").asText()));
            }
            CategoryModel.Overlay overlay = model.overlay(examples, scenario.get("weight").asDouble());
            for (JsonNode q : scenario.get("queries")) {
                assertSameAsPython(model.predict(q.get("title").asText(), overlay), q);
            }
        }
    }

    @Test
    void featuresAreWordsAndCharacterPieces() {
        List<String> f = model.extract("Gym hari dada");
        assertTrue(f.contains("w:gym"));
        assertTrue(f.contains("c:^gym"));
        assertTrue(f.contains("c:gym$"));
        assertEquals(f.size(), f.stream().distinct().count(), "a feature counts once per title");
    }

    @Test
    void capitalsAccentsAndPunctuationDoNotMatter() {
        assertEquals(CategoryModel.titleKey("Kafé  Nongkrong!"), CategoryModel.titleKey("kafe nongkrong"));
        assertEquals(model.extract("Rapat, Kelompok PBO"), model.extract("rapat kelompok pbo"));
    }

    @Test
    void percentagesAddUpToOne() {
        double sum = model.predict("Belanja bulanan").scores().stream().mapToDouble(CategoryModel.Score::p).sum();
        assertEquals(1.0, sum, 1e-9);
    }

    @Test
    void obviousTitlesAreSuggested() {
        assertEquals("kuliah", model.predict("Rapat kelompok PBO").cat());
        assertEquals("olahraga", model.predict("Gym hari dada").cat());
        assertEquals("kerja", model.predict("Meeting dengan klien").cat());
        assertTrue(model.predict("Meeting dengan klien").suggest());
    }

    @Test
    void staysQuietWhenItKnowsNothing() {
        for (String title : List.of("", "   ", "!!!", "Zzzqx wvut")) {
            assertFalse(model.predict(title).suggest(), "\"" + title + "\" should not be suggested");
        }
    }

    @Test
    void aCorrectionTeachesTheNextGuessWithoutTouchingTheSharedModel() {
        CategoryModel.Prediction before = model.predict("Rapat Jelantara");
        CategoryModel.Overlay mine = model.overlay(List.of(
                new CategoryModel.Example("Jelantara", "kuliah"),
                new CategoryModel.Example("Ngerjain Jelantara", "kuliah"),
                new CategoryModel.Example("Rapat Jelantara", "kuliah")), model.feedbackWeight());
        CategoryModel.Prediction after = model.predict("Rapat Jelantara", mine);

        assertEquals("kuliah", after.cat());
        assertTrue(after.confidence() > before.confidence());
        assertTrue(after.suggest());
        // everybody else still gets the shared answer
        assertEquals(before, model.predict("Rapat Jelantara"));
    }

    @Test
    void unknownCategoriesInCorrectionsAreIgnored() {
        assertTrue(model.overlay(List.of(new CategoryModel.Example("x", "bogus")), 3).isEmpty());
    }
}

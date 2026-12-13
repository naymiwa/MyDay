package com.myday.ml;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Guesses the category of an activity from its title (Naive Bayes text classifier).
 *
 * The numbers inside (word counts per category) come from ml/train.py, which saves them in
 * src/main/resources/ml/category-model.json. Here we only read that file and do the maths,
 * so the server needs no extra libraries and uses very little memory.
 *
 * How a guess is made:
 *   1. The title is cut into features: words, word pairs and small character pieces (extract).
 *   2. Every category gets a score: how common the category is, plus how typical each feature
 *      is for it, in the Naive Bayes formula.
 *   3. The scores are softened with a "temperature" (fitted in training) so that the percentage
 *      shown is honest, then turned into percentages that add up to 100%.
 *
 * Learning from corrections: an {@link Overlay} holds extra counts from one user's corrections.
 * It is added on top of the shared counts, so a correction changes the next guess at once
 * without any retraining, and never changes what other users see.
 *
 * extract() must match ml/features.py exactly; CategoryModelTest compares the two.
 */
public final class CategoryModel {

    /** A title the user filed under a category. */
    public record Example(String title, String cat) {
    }

    /** One category and its probability (0 to 1). */
    public record Score(String cat, double p) {
    }

    /**
     * @param cat           the most likely category
     * @param confidence    its probability (0 to 1)
     * @param suggest       true when the guess is worth showing (sure enough, and the title has known words)
     * @param scores        all categories, most likely first
     * @param knownFeatures how many features of the title the model has seen before
     */
    public record Prediction(String cat, double confidence, boolean suggest, List<Score> scores, int knownFeatures) {
    }

    /** Extra counts learned from one user's corrections, added on top of the shared model. */
    public static final class Overlay {
        private final Map<String, double[]> counts = new HashMap<>();
        private final double[] docs;
        private final double[] totals;
        private int newFeatures;

        private Overlay(int classes) {
            this.docs = new double[classes];
            this.totals = new double[classes];
        }

        public boolean isEmpty() {
            return Arrays.stream(docs).sum() == 0;
        }
    }

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final String RESOURCE = "/ml/category-model.json";

    private final String version;
    private final List<String> classes;
    private final Map<String, double[]> counts;     // feature -> how many training titles of each category had it
    private final double[] classDocs;                // training titles per category
    private final double[] classTotals;              // all feature counts per category
    private final double alpha;
    private final double temperature;
    private final double threshold;
    private final double feedbackWeight;
    private final boolean bigrams;
    private final boolean binary;
    private final int[] charNgrams;

    private CategoryModel(JsonNode root) {
        this.version = root.get("version").asText();
        this.classes = new ArrayList<>();
        root.get("classes").forEach(c -> classes.add(c.asText()));
        int k = classes.size();
        this.alpha = root.get("alpha").asDouble();
        this.temperature = root.get("temperature").asDouble();
        this.threshold = root.get("threshold").asDouble();
        this.feedbackWeight = root.get("feedback_weight").asDouble();
        JsonNode cfg = root.get("config");
        this.bigrams = cfg.get("bigrams").asBoolean();
        this.binary = cfg.get("binary").asBoolean();
        this.charNgrams = new int[cfg.get("char_ngrams").size()];
        for (int i = 0; i < charNgrams.length; i++) {
            charNgrams[i] = cfg.get("char_ngrams").get(i).asInt();
        }
        this.classDocs = new double[k];
        for (int c = 0; c < k; c++) {
            classDocs[c] = root.get("class_docs").get(c).asDouble();
        }
        this.counts = new HashMap<>();
        this.classTotals = new double[k];
        Iterator<Map.Entry<String, JsonNode>> it = root.get("features").fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            double[] row = new double[k];
            for (int c = 0; c < k; c++) {
                row[c] = e.getValue().get(c).asDouble();
                classTotals[c] += row[c];
            }
            counts.put(e.getKey(), row);
        }
    }

    public static CategoryModel load(InputStream in) throws IOException {
        return new CategoryModel(new ObjectMapper().readTree(in));
    }

    /** Loads the model that ships inside the jar. */
    public static CategoryModel loadDefault() {
        try (InputStream in = CategoryModel.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + RESOURCE + ". Run ml/train.py to create it.");
            }
            return load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String version() {
        return version;
    }

    public List<String> classes() {
        return classes;
    }

    public double feedbackWeight() {
        return feedbackWeight;
    }

    // ------------------------------------------------------------ text -> features

    /** Lower-case, drop accents, keep a-z and 0-9, split on everything else. */
    static List<String> tokens(String text) {
        String t = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFKD);
        t = MARKS.matcher(t).replaceAll("");
        t = NOT_ALNUM.matcher(t).replaceAll(" ").trim();
        return t.isEmpty() ? List.of() : Arrays.asList(t.split(" "));
    }

    /** The same title always gives the same key, whatever its capitals, accents or punctuation. */
    public static String titleKey(String title) {
        return String.join(" ", tokens(title));
    }

    /** Features of a title: words (w:), word pairs (b:) and character pieces (c:). Same as ml/features.py. */
    public List<String> extract(String text) {
        List<String> toks = tokens(text);
        List<String> feats = new ArrayList<>();
        for (String t : toks) {
            feats.add("w:" + t);
        }
        if (bigrams) {
            for (int i = 0; i + 1 < toks.size(); i++) {
                feats.add("b:" + toks.get(i) + "_" + toks.get(i + 1));
            }
        }
        for (String t : toks) {
            String padded = "^" + t + "$";
            for (int n : charNgrams) {
                for (int i = 0; i + n <= padded.length(); i++) {
                    feats.add("c:" + padded.substring(i, i + n));
                }
            }
        }
        return binary ? new ArrayList<>(new LinkedHashSet<>(feats)) : feats;
    }

    // ------------------------------------------------------------ learning from corrections

    /** Builds the extra counts for a user's corrections. Each correction counts like "weight" training titles. */
    public Overlay overlay(List<Example> examples, double weight) {
        Overlay ov = new Overlay(classes.size());
        for (Example e : examples) {
            int c = classes.indexOf(e.cat());
            if (c < 0) {
                continue;
            }
            ov.docs[c] += weight;
            for (String f : extract(e.title())) {
                ov.counts.computeIfAbsent(f, x -> new double[classes.size()])[c] += weight;
                ov.totals[c] += weight;
            }
        }
        ov.newFeatures = (int) ov.counts.keySet().stream().filter(f -> !counts.containsKey(f)).count();
        return ov;
    }

    // ------------------------------------------------------------ prediction

    public Prediction predict(String title) {
        return predict(title, null);
    }

    public Prediction predict(String title, Overlay ov) {
        int k = classes.size();
        int vocab = counts.size() + (ov == null ? 0 : ov.newFeatures);
        double totalDocs = 0;
        for (int c = 0; c < k; c++) {
            totalDocs += classDocs[c] + (ov == null ? 0 : ov.docs[c]);
        }
        double[] score = new double[k];
        double[] logDenominator = new double[k];
        for (int c = 0; c < k; c++) {
            score[c] = Math.log((classDocs[c] + (ov == null ? 0 : ov.docs[c])) / totalDocs);
            logDenominator[c] = Math.log(classTotals[c] + (ov == null ? 0 : ov.totals[c]) + alpha * vocab);
        }
        int known = 0;
        for (String f : extract(title)) {
            double[] shared = counts.get(f);
            double[] mine = ov == null ? null : ov.counts.get(f);
            if (shared == null && mine == null) {
                continue;
            }
            known++;
            for (int c = 0; c < k; c++) {
                double n = (shared == null ? 0 : shared[c]) + (mine == null ? 0 : mine[c]);
                score[c] += Math.log(n + alpha) - logDenominator[c];
            }
        }
        double[] p = softmax(score, temperature);
        List<Score> ranked = new ArrayList<>();
        for (int c = 0; c < k; c++) {
            ranked.add(new Score(classes.get(c), p[c]));
        }
        ranked.sort(Comparator.comparingDouble(Score::p).reversed());
        Score top = ranked.get(0);
        return new Prediction(top.cat(), top.p(), known > 0 && top.p() >= threshold, ranked, known);
    }

    private static double[] softmax(double[] z, double temperature) {
        double max = Double.NEGATIVE_INFINITY;
        for (double v : z) {
            max = Math.max(max, v);
        }
        double[] out = new double[z.length];
        double sum = 0;
        for (int i = 0; i < z.length; i++) {
            out[i] = Math.exp((z[i] - max) / temperature);
            sum += out[i];
        }
        for (int i = 0; i < z.length; i++) {
            out[i] /= sum;
        }
        return out;
    }
}

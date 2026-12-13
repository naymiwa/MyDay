package com.myday.ml;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Suggests a category for a title, using the shared model plus the logged-in person's own corrections.
 *
 * A person's corrections are kept in the database. Their extra counts are built once and kept in a
 * small in-memory cache, and thrown away whenever that person adds a correction.
 */
@Service
public class CategoryService {

    /** How many of a person's newest corrections are used. */
    private static final int USED = 300;
    /** How many are kept in the database before the oldest are dropped. */
    private static final int STORED = 1000;
    private static final int CACHED_PEOPLE = 500;

    /** The answer plus whether the person's own corrections took part. */
    public record Suggestion(CategoryModel.Prediction prediction, boolean personalized, String model) {
    }

    private final CategoryModel model = CategoryModel.loadDefault();
    private final CategoryFeedbackRepository feedback;
    private final Map<Long, CategoryModel.Overlay> cache = Collections.synchronizedMap(
            new LinkedHashMap<Long, CategoryModel.Overlay>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, CategoryModel.Overlay> eldest) {
                    return size() > CACHED_PEOPLE;
                }
            });

    public CategoryService(CategoryFeedbackRepository feedback) {
        this.feedback = feedback;
    }

    public boolean isCategory(String cat) {
        return model.classes().contains(cat);
    }

    public Suggestion suggest(Long ownerId, String title) {
        CategoryModel.Overlay mine = overlayFor(ownerId);
        return new Suggestion(model.predict(title, mine), !mine.isEmpty(), model.version());
    }

    /** Remembers "this title belongs in this category" for this person (replacing an older correction of the same title). */
    public void learn(Long ownerId, String title, String cat) {
        String key = CategoryModel.titleKey(title);
        if (key.isEmpty() || !isCategory(cat)) {
            return;
        }
        feedback.deleteByOwnerIdAndTitleKey(ownerId, key);
        feedback.save(new CategoryFeedback(ownerId, title.trim(), key, cat));
        if (feedback.countByOwnerId(ownerId) > STORED) {
            feedback.deleteAllInBatch(feedback.findByOwnerIdOrderByIdAsc(ownerId, PageRequest.of(0, 100)));
        }
        cache.remove(ownerId);
    }

    private CategoryModel.Overlay overlayFor(Long ownerId) {
        CategoryModel.Overlay cached = cache.get(ownerId);
        if (cached != null) {
            return cached;
        }
        List<CategoryModel.Example> examples = feedback.findTop300ByOwnerIdOrderByIdDesc(ownerId).stream()
                .map(f -> new CategoryModel.Example(f.getTitle(), f.getCat()))
                .toList();
        CategoryModel.Overlay built = model.overlay(examples, model.feedbackWeight());
        cache.put(ownerId, built);
        return built;
    }
}

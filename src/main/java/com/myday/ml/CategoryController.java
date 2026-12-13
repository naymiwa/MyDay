package com.myday.ml;

import com.myday.account.CurrentAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * The smart category suggestion. Needs a logged-in account (like the rest of /api).
 *
 *   POST /api/categorize            {"title": "Rapat kelompok PBO"}
 *        -> {"cat": "kuliah", "confidence": 0.87, "suggest": true, "scores": [...], ...}
 *           "suggest" is false when the model is not sure enough; the page then shows nothing.
 *   POST /api/categorize/feedback   {"title": "Rapat kelompok PBO", "cat": "kuliah"}
 *        -> 204. Teaches the model that this person files this title under this category.
 */
@RestController
@RequestMapping("/api/categorize")
public class CategoryController {

    public record Query(
            @NotBlank(message = "Please enter an activity name.")
            @Size(max = 80, message = "Activity name is too long (max 80 characters).")
            String title) {
    }

    public record Feedback(
            @NotBlank(message = "Please enter an activity name.")
            @Size(max = 80, message = "Activity name is too long (max 80 characters).")
            String title,
            @NotBlank(message = "Unknown category.")
            @Pattern(regexp = "kuliah|kerja|pribadi|olahraga|lainnya", message = "Unknown category.")
            String cat) {
    }

    public record Result(String cat, double confidence, boolean suggest, List<CategoryModel.Score> scores,
                         boolean personalized, String model) {
    }

    private final CategoryService categories;
    private final CurrentAccount current;

    public CategoryController(CategoryService categories, CurrentAccount current) {
        this.categories = categories;
        this.current = current;
    }

    @PostMapping
    public Result categorize(@Valid @RequestBody Query query) {
        CategoryService.Suggestion s = categories.suggest(current.id(), query.title());
        CategoryModel.Prediction p = s.prediction();
        return new Result(p.cat(), p.confidence(), p.suggest(), p.scores(), s.personalized(), s.model());
    }

    @PostMapping("/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void feedback(@Valid @RequestBody Feedback feedback) {
        categories.learn(current.id(), feedback.title(), feedback.cat());
    }

    /** Sends the first validation message back as {"message": "..."} so the page can show it. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst().map(f -> f.getDefaultMessage()).orElse("Invalid data.");
        return ResponseEntity.badRequest().body(Map.of("message", msg));
    }
}

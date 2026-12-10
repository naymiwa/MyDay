package com.myday.activity;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * REST API used by the web page (static/index.html).
 *
 *   GET    /api/activities             all activities
 *   GET    /api/activities?date=...    activities on one day (YYYY-MM-DD)
 *   POST   /api/activities             add
 *   PUT    /api/activities/{id}        edit (also used to mark done)
 *   DELETE /api/activities/{id}        delete
 */
@RestController
@RequestMapping("/api/activities")
public class ActivityController {

    private final ActivityRepository repository;

    public ActivityController(ActivityRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<Activity> list(@RequestParam(required = false) LocalDate date) {
        List<Activity> all = repository.findAll();
        if (date == null) {
            return all;
        }
        return all.stream().filter(a -> a.getDate().equals(date)).toList();
    }

    @GetMapping("/{id}")
    public Activity get(@PathVariable Long id) {
        return repository.findById(id).orElseThrow(this::notFound);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Activity create(@Valid @RequestBody Activity activity) {
        checkTimes(activity);
        activity.setId(null);
        return repository.save(activity);
    }

    @PutMapping("/{id}")
    public Activity update(@PathVariable Long id, @Valid @RequestBody Activity activity) {
        if (!repository.existsById(id)) {
            throw notFound();
        }
        checkTimes(activity);
        activity.setId(id);
        return repository.save(activity);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        if (!repository.existsById(id)) {
            throw notFound();
        }
        repository.deleteById(id);
    }

    /** Sends the first validation message back as {"message": "..."} so the page can show it. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst().map(f -> f.getDefaultMessage()).orElse("Invalid data.");
        return ResponseEntity.badRequest().body(Map.of("message", msg));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", String.valueOf(e.getReason())));
    }

    private void checkTimes(Activity a) {
        if (a.getEnd() != null && !a.getEnd().isEmpty() && a.getEnd().compareTo(a.getStart()) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End time must be after the start time.");
        }
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity not found.");
    }
}

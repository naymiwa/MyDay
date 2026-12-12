package com.myday.activity;

import com.myday.account.CurrentAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API used by the web page (static/index.html). Needs a logged-in account,
 * and only ever reads or changes that account's activities.
 *
 *   GET    /api/activities                   all your activities
 *   GET    /api/activities?date=...          your activities on one day (YYYY-MM-DD)
 *   POST   /api/activities                   add (with "repeat": daily/weekly/monthly and
 *                                            "repeatUntil" it adds one copy per date, up to 1 year)
 *   POST   /api/activities/bulk              put back a list of activities (used by "Undo")
 *   PUT    /api/activities/{id}?scope=one    edit one activity (also used to mark done)
 *   PUT    /api/activities/{id}?scope=all    edit every activity in the same series
 *   DELETE /api/activities/{id}?scope=one    delete one activity
 *   DELETE /api/activities/{id}?scope=all    delete every activity in the same series
 */
@RestController
@RequestMapping("/api/activities")
public class ActivityController {

    private final ActivityRepository repository;
    private final CurrentAccount current;

    public ActivityController(ActivityRepository repository, CurrentAccount current) {
        this.repository = repository;
        this.current = current;
    }

    @GetMapping
    public List<Activity> list(@RequestParam(required = false) LocalDate date) {
        Long owner = current.id();
        return date == null
                ? repository.findByOwnerIdOrderByDateAscStartAsc(owner)
                : repository.findByOwnerIdAndDateOrderByStartAsc(owner, date);
    }

    @GetMapping("/{id}")
    public Activity get(@PathVariable Long id) {
        return find(id, current.id());
    }

    /** Returns every activity that was created: one, or one per date for a repeat. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public List<Activity> create(@Valid @RequestBody Activity activity) {
        checkTimes(activity);
        activity.setId(null);
        activity.setDone(false);
        activity.setOwnerId(current.id());

        if ("none".equals(activity.getRepeat())) {
            activity.setSeriesId(null);
            return List.of(repository.save(activity));
        }

        LocalDate first = activity.getDate();
        LocalDate maxEnd = first.plusYears(1);
        LocalDate until = activity.getRepeatUntil() == null ? maxEnd : activity.getRepeatUntil();
        if (until.isBefore(first)) {
            throw badRequest("The repeat end date must be on or after the start date.");
        }
        if (until.isAfter(maxEnd)) {
            throw badRequest("Repeats can last up to 1 year.");
        }

        activity.setSeriesId(UUID.randomUUID().toString());
        List<Activity> copies = new ArrayList<>();
        for (int i = 0; ; i++) {
            // Always count from the first date, so a monthly repeat on the 31st
            // lands on the last day of shorter months and returns to the 31st after.
            LocalDate d = switch (activity.getRepeat()) {
                case "daily" -> first.plusDays(i);
                case "weekly" -> first.plusWeeks(i);
                default -> first.plusMonths(i);
            };
            if (d.isAfter(until)) {
                break;
            }
            copies.add(activity.copyOn(d));
        }
        return repository.saveAll(copies);
    }

    /** Saves a list of activities again, keeping their series, repeat and done state (for "Undo"). */
    @PostMapping("/bulk")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public List<Activity> restore(@RequestBody List<@Valid Activity> activities) {
        if (activities.size() > 400) {
            throw badRequest("Too many activities at once.");
        }
        Long owner = current.id();
        for (Activity a : activities) {
            if (a.getTitle() == null || a.getTitle().isBlank() || a.getDate() == null || a.getStart() == null) {
                throw badRequest("Some activities are missing a name, date or start time.");
            }
            checkTimes(a);
            a.setId(null);
            a.setOwnerId(owner);
        }
        return repository.saveAll(activities);
    }

    /**
     * scope=one: changes only this activity.
     * scope=all: this activity gets every change; the others in its series get the
     *            new name, times, category and notes (their dates and done state stay).
     * Returns every activity that changed.
     */
    @PutMapping("/{id}")
    @Transactional
    public List<Activity> update(@PathVariable Long id,
                                 @RequestParam(defaultValue = "one") String scope,
                                 @Valid @RequestBody Activity changes) {
        Long owner = current.id();
        Activity existing = find(id, owner);
        checkTimes(changes);

        // The owner, repeat and series cannot be changed by editing.
        changes.setId(id);
        changes.setOwnerId(owner);
        changes.setRepeat(existing.getRepeat());
        changes.setSeriesId(existing.getSeriesId());

        if (!"all".equals(scope) || existing.getSeriesId() == null) {
            return List.of(repository.save(changes));
        }

        List<Activity> changed = new ArrayList<>();
        for (Activity a : repository.findByOwnerIdAndSeriesId(owner, existing.getSeriesId())) {
            if (a.getId().equals(id)) {
                continue;
            }
            a.copyDetailsFrom(changes);
            changed.add(a);
        }
        changed.add(changes);
        return repository.saveAll(changed);
    }

    /** scope=one deletes this activity; scope=all deletes its whole series. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id, @RequestParam(defaultValue = "one") String scope) {
        Long owner = current.id();
        Activity existing = find(id, owner);
        if ("all".equals(scope) && existing.getSeriesId() != null) {
            repository.deleteAll(repository.findByOwnerIdAndSeriesId(owner, existing.getSeriesId()));
        } else {
            repository.delete(existing);
        }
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

    /** Your activity with this id; another account's activity is "not found" too. */
    private Activity find(Long id, Long owner) {
        return repository.findByIdAndOwnerId(id, owner).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Activity not found."));
    }

    private void checkTimes(Activity a) {
        if (a.getEnd() != null && !a.getEnd().isEmpty() && a.getEnd().compareTo(a.getStart()) <= 0) {
            throw badRequest("End time must be after the start time.");
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

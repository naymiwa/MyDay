package com.myday.activity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * One activity in the schedule, saved in the "activities" table.
 *
 * A repeating activity (daily, weekly or monthly) is stored as one Activity per date.
 * All copies share the same "seriesId", so they can be edited or deleted together.
 * Every activity belongs to one account ("ownerId"); people only see their own.
 *
 * Some columns get other names because DATE, END and REPEAT are SQL words.
 */
@Entity
@Table(name = "activities", indexes = {
        @Index(name = "idx_activities_owner_date", columnList = "owner_id, activity_date"),
        @Index(name = "idx_activities_series", columnList = "series_id")
})
public class Activity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The account this activity belongs to (never sent to the page). */
    @JsonIgnore
    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @NotBlank(message = "Please enter an activity name.")
    @Size(max = 80, message = "Activity name is too long (max 80 characters).")
    @Column(nullable = false, length = 80)
    private String title;

    @NotNull(message = "Date is required.")
    @Column(name = "activity_date", nullable = false)
    private LocalDate date;

    @NotBlank(message = "Start time is required.")
    @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Start time must look like 08:30.")
    @Column(name = "start_time", nullable = false, length = 5)
    private String start;

    @Pattern(regexp = "^$|^([01]\\d|2[0-3]):[0-5]\\d$", message = "End time must look like 09:30.")
    @Column(name = "end_time", nullable = false, length = 5)
    private String end = "";

    /** kuliah, kerja, pribadi, olahraga or lainnya (shown as Class, Work, Personal, Exercise, Other). */
    @Pattern(regexp = "kuliah|kerja|pribadi|olahraga|lainnya", message = "Unknown category.")
    @Column(nullable = false, length = 20)
    private String cat = "lainnya";

    @Size(max = 200, message = "Notes are too long (max 200 characters).")
    @Column(nullable = false, length = 200)
    private String note = "";

    private boolean done;

    /** none, daily, weekly or monthly. */
    @Pattern(regexp = "none|daily|weekly|monthly", message = "Repeat must be none, daily, weekly or monthly.")
    @Column(name = "repeat_rule", nullable = false, length = 10)
    private String repeat = "none";

    /** Shared by every copy of a repeating activity; null for a one-off activity. */
    @Column(name = "series_id", length = 36)
    private String seriesId;

    /** Last date of a repeat (only read when creating, never sent back). Up to 1 year after "date". */
    @Transient
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private LocalDate repeatUntil;

    public Activity() {
    }

    public Activity(String title, LocalDate date, String start, String end, String cat, String note, boolean done) {
        this.title = title;
        this.date = date;
        this.start = start;
        this.end = end;
        this.cat = cat;
        this.note = note;
        this.done = done;
    }

    /** A new copy of this activity on another date (not saved yet, not done). */
    public Activity copyOn(LocalDate newDate) {
        Activity a = new Activity(title, newDate, start, end, cat, note, false);
        a.setRepeat(repeat);
        a.setSeriesId(seriesId);
        a.setOwnerId(ownerId);
        return a;
    }

    /** Copies the details shared by a series: name, times, category and notes (not date or done). */
    public void copyDetailsFrom(Activity other) {
        setTitle(other.getTitle());
        setStart(other.getStart());
        setEnd(other.getEnd());
        setCat(other.getCat());
        setNote(other.getNote());
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title == null ? null : title.trim(); }

    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }

    public String getStart() { return start; }
    public void setStart(String start) { this.start = start; }

    public String getEnd() { return end; }
    public void setEnd(String end) { this.end = end == null ? "" : end; }

    public String getCat() { return cat; }
    public void setCat(String cat) { this.cat = cat == null ? "lainnya" : cat; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note == null ? "" : note.trim(); }

    public boolean isDone() { return done; }
    public void setDone(boolean done) { this.done = done; }

    public String getRepeat() { return repeat; }
    public void setRepeat(String repeat) { this.repeat = repeat == null || repeat.isBlank() ? "none" : repeat; }

    public String getSeriesId() { return seriesId; }
    public void setSeriesId(String seriesId) { this.seriesId = seriesId; }

    public LocalDate getRepeatUntil() { return repeatUntil; }
    public void setRepeatUntil(LocalDate repeatUntil) { this.repeatUntil = repeatUntil; }
}

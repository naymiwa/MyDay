package com.myday.activity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * One activity in the schedule.
 *
 * Database step (later): add @Entity on this class and
 * @Id @GeneratedValue(strategy = GenerationType.IDENTITY) on "id".
 * Rename the columns "start"/"end" with @Column(name = "start_time") / @Column(name = "end_time"),
 * because END is a reserved word in SQL.
 */
public class Activity {

    private Long id;

    @NotBlank(message = "Please enter an activity name.")
    @Size(max = 80, message = "Activity name is too long (max 80 characters).")
    private String title;

    @NotNull(message = "Date is required.")
    private LocalDate date;

    @NotBlank(message = "Start time is required.")
    @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Start time must look like 08:30.")
    private String start;

    @Pattern(regexp = "^$|^([01]\\d|2[0-3]):[0-5]\\d$", message = "End time must look like 09:30.")
    private String end = "";

    /** kuliah, kerja, pribadi, olahraga or lainnya (shown as Class, Work, Personal, Exercise, Other). */
    @Pattern(regexp = "kuliah|kerja|pribadi|olahraga|lainnya", message = "Unknown category.")
    private String cat = "lainnya";

    @Size(max = 200, message = "Notes are too long (max 200 characters).")
    private String note = "";

    private boolean done;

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

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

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
}

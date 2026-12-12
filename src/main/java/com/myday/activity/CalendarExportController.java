package com.myday.activity;

import com.myday.account.CurrentAccount;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Exports your activities as an iCalendar (.ics) file that Google Calendar, Outlook
 * and Apple Calendar can import.
 *
 *   GET /api/activities/export.ics                          every activity
 *   GET /api/activities/export.ics?from=2026-12-01&to=...   only activities between two dates
 *
 * Times are written without a time zone ("floating"), so the calendar app
 * uses its own time zone: 08:00 in MyDay stays 08:00 in Google Calendar.
 */
@RestController
public class CalendarExportController {

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    private static final Map<String, String> CATEGORY_NAMES = Map.of(
            "kuliah", "Class", "kerja", "Work", "pribadi", "Personal", "olahraga", "Exercise", "lainnya", "Other");

    private final ActivityRepository repository;
    private final CurrentAccount current;

    public CalendarExportController(ActivityRepository repository, CurrentAccount current) {
        this.repository = repository;
        this.current = current;
    }

    @GetMapping("/api/activities/export.ics")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) LocalDate from,
                                         @RequestParam(required = false) LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end date must be on or after the start date.");
        }
        Long owner = current.id();
        List<Activity> activities = repository.findByOwnerIdAndDateBetweenOrderByDateAscStartAsc(
                owner, from == null ? LocalDate.of(1900, 1, 1) : from, to == null ? LocalDate.of(9999, 12, 31) : to);

        byte[] body = toIcs(activities).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"myday.ics\"")
                .body(body);
    }

    /** Sends errors back as {"message": "..."}, like ActivityController does. */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", String.valueOf(e.getReason())));
    }

    /** Builds the whole calendar file. Lines end with CRLF, as the iCalendar standard (RFC 5545) requires. */
    static String toIcs(List<Activity> activities) {
        String stamp = LocalDateTime.now(ZoneOffset.UTC).format(UTC);
        StringBuilder out = new StringBuilder();
        line(out, "BEGIN:VCALENDAR");
        line(out, "VERSION:2.0");
        line(out, "PRODID:-//MyDay//Schedule//EN");
        line(out, "CALSCALE:GREGORIAN");
        line(out, "METHOD:PUBLISH");
        line(out, "X-WR-CALNAME:MyDay");

        for (Activity a : activities) {
            LocalDateTime start = a.getDate().atTime(LocalTime.parse(a.getStart()));
            // No end time: make it a 1-hour event.
            LocalDateTime end = a.getEnd() == null || a.getEnd().isEmpty()
                    ? start.plusHours(1)
                    : a.getDate().atTime(LocalTime.parse(a.getEnd()));

            line(out, "BEGIN:VEVENT");
            line(out, "UID:myday-" + a.getId() + "@myday");
            line(out, "DTSTAMP:" + stamp);
            line(out, "DTSTART:" + start.format(LOCAL));
            line(out, "DTEND:" + end.format(LOCAL));
            line(out, "SUMMARY:" + text(a.getTitle()));
            if (a.getNote() != null && !a.getNote().isEmpty()) {
                line(out, "DESCRIPTION:" + text(a.getNote()));
            }
            line(out, "CATEGORIES:" + text(CATEGORY_NAMES.getOrDefault(a.getCat(), "Other")));
            line(out, "END:VEVENT");
        }
        line(out, "END:VCALENDAR");
        return out.toString();
    }

    /** Escapes text values: backslash, semicolon, comma and new lines. */
    static String text(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n");
    }

    /** Adds one line, folded so no line is longer than 75 bytes (long lines continue after CRLF + space). */
    private static void line(StringBuilder out, String content) {
        int bytes = 0;
        int limit = 75;
        for (int i = 0; i < content.length(); ) {
            int cp = content.codePointAt(i);
            int size = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > limit) {
                out.append("\r\n ");
                bytes = 1;
                limit = 75;
            }
            out.appendCodePoint(cp);
            bytes += size;
            i += Character.charCount(cp);
        }
        out.append("\r\n");
    }
}

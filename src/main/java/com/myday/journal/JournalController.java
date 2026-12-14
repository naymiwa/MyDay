package com.myday.journal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.myday.account.CurrentAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Journal pages and their photos. Everything is limited to the logged-in account.
 *
 *   GET    /api/journal                 history: newest first, a short preview of each page
 *   GET    /api/journal/{id}            one page
 *   POST   /api/journal                 new page   {date, title, body, paper, items}
 *   PUT    /api/journal/{id}            save a page
 *   DELETE /api/journal/{id}            delete a page and its photos
 *   POST   /api/journal/images          upload a photo (multipart field "file": JPEG, PNG or WebP)  -> {"id": 7}
 *   GET    /api/journal/images/{id}     the photo
 */
@RestController
@RequestMapping("/api/journal")
public class JournalController {

    /** One photo, after the page has shrunk it (about 1600 px). */
    static final int MAX_IMAGE_BYTES = 1_500_000;
    /** All photos of one person together. Keeps a free database from filling up. */
    static final long MAX_TOTAL_BYTES = 30_000_000L;
    static final int MAX_ITEMS = 40;
    static final int MAX_PHOTOS = 10;

    /** A sticker or photo on a page. x, y and w are fractions of the page width (so it scales on any screen). */
    public record Item(String type, String key, Long imageId, double x, double y, double w, double r) {
    }

    public record Page(
            @NotNull(message = "Please pick a date.") LocalDate date,
            @Size(max = 80, message = "Title is too long (max 80 characters).") String title,
            @Size(max = 10000, message = "The page is too long (max 10,000 characters).") String body,
            @Pattern(regexp = "grid|lines|dots|plain", message = "Unknown paper.") String paper,
            List<Item> items) {
    }

    public record Full(Long id, LocalDate date, String title, String body, String paper, List<Item> items,
                       Instant createdAt, Instant updatedAt) {
    }

    public record Summary(Long id, LocalDate date, String title, String preview, String paper,
                          List<String> stickers, Long photoId, int photos, Instant updatedAt) {
    }

    private final JournalEntryRepository entries;
    private final JournalImageRepository images;
    private final CurrentAccount current;
    private final ObjectMapper json;

    public JournalController(JournalEntryRepository entries, JournalImageRepository images,
                             CurrentAccount current, ObjectMapper json) {
        this.entries = entries;
        this.images = images;
        this.current = current;
        this.json = json;
    }

    // ------------------------------------------------------------------ pages

    @GetMapping
    public List<Summary> history() {
        return entries.findByOwnerIdOrderByDateDescCreatedAtDesc(current.id()).stream().map(this::summary).toList();
    }

    @GetMapping("/{id}")
    public Full one(@PathVariable Long id) {
        return full(find(id, current.id()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Full create(@Valid @RequestBody Page page) {
        Long owner = current.id();
        JournalEntry e = new JournalEntry(owner);
        List<Item> items = check(page.items());
        e = entries.save(fill(e, page, items));   // first save gives the page its id
        linkPhotos(owner, e.getId(), items);
        return full(e);
    }

    @PutMapping("/{id}")
    @Transactional
    public Full update(@PathVariable Long id, @Valid @RequestBody Page page) {
        Long owner = current.id();
        JournalEntry e = find(id, owner);
        List<Item> items = check(page.items());
        linkPhotos(owner, e.getId(), items);
        e.touch();
        return full(entries.save(fill(e, page, items)));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id) {
        Long owner = current.id();
        JournalEntry e = find(id, owner);
        images.deleteForEntry(owner, e.getId());
        entries.delete(e);
    }

    // ------------------------------------------------------------------ photos

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Long> upload(@RequestParam("file") MultipartFile file) throws IOException {
        Long owner = current.id();
        if (file.isEmpty()) throw bad("The photo is empty.");
        if (file.getSize() > MAX_IMAGE_BYTES) throw bad("This photo is too big (max 1.5 MB).");
        byte[] data = file.getBytes();
        String type = imageType(data);
        if (type == null) throw bad("Please choose a JPEG, PNG or WebP photo.");
        images.deleteOrphans(owner, Instant.now().minus(1, ChronoUnit.DAYS));
        if (images.totalBytes(owner) + data.length > MAX_TOTAL_BYTES) {
            throw new ResponseStatusException(HttpStatus.INSUFFICIENT_STORAGE,
                    "Your journal photo space is full (30 MB). Delete some photos or pages first.");
        }
        return Map.of("id", images.save(new JournalImage(owner, type, data)).getId());
    }

    @GetMapping("/images/{id}")
    public ResponseEntity<byte[]> image(@PathVariable Long id, WebRequest request) {
        Long owner = current.id();
        if (images.refs(owner, List.of(id)).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo not found.");
        }
        // The browser may keep a copy, but must ask first every time ("no-cache"). Only after the
        // owner check above may it reuse that copy, so on a shared computer the next person who
        // logs in never gets someone else's photo from the browser's cache.
        String etag = "\"img-" + id + "\"";
        if (request.checkNotModified(etag)) return null;   // 304: use your copy
        JournalImage img = images.findByIdAndOwnerId(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo not found."));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(img.getContentType()))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .eTag(etag)
                .header("Content-Disposition", "inline")
                .body(img.getData());
    }

    /** Looks at the first bytes instead of trusting the file name or the browser. Only real photos pass. */
    static String imageType(byte[] d) {
        if (d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "image/png";
        if (d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') return "image/webp";
        return null;
    }

    // ------------------------------------------------------------------ helpers

    private JournalEntry find(Long id, Long owner) {
        return entries.findByIdAndOwnerId(id, owner)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journal page not found."));
    }

    private JournalEntry fill(JournalEntry e, Page p, List<Item> items) {
        e.setDate(p.date());
        e.setTitle(p.title() == null ? "" : p.title().strip());
        e.setBody(p.body() == null ? "" : p.body());
        e.setPaper(p.paper() == null ? "grid" : p.paper());
        try {
            e.setItems(json.writeValueAsString(items));
        } catch (JsonProcessingException ex) {
            throw bad("Invalid stickers.");
        }
        return e;
    }

    /** Checks every sticker and photo, and keeps the numbers inside the page. */
    private List<Item> check(List<Item> in) {
        if (in == null) return List.of();
        if (in.size() > MAX_ITEMS) throw bad("Too many stickers and photos on one page (max " + MAX_ITEMS + ").");
        List<Item> out = new ArrayList<>();
        int photos = 0;
        for (Item i : in) {
            if (i == null) throw bad("Invalid sticker.");
            double x = clamp(i.x(), 0, 1), y = clamp(i.y(), 0, 6), w = clamp(i.w(), 0.06, 1), r = clamp(i.r(), -180, 180);
            if ("sticker".equals(i.type())) {
                if (i.key() == null || !i.key().matches("[a-z0-9-]{1,30}")) throw bad("Unknown sticker.");
                out.add(new Item("sticker", i.key(), null, x, y, w, r));
            } else if ("photo".equals(i.type())) {
                if (i.imageId() == null) throw bad("Invalid photo.");
                if (++photos > MAX_PHOTOS) throw bad("Too many photos on one page (max " + MAX_PHOTOS + ").");
                out.add(new Item("photo", null, i.imageId(), x, y, w, r));
            } else {
                throw bad("Invalid sticker.");
            }
        }
        return out;
    }

    /** The page's photos must be this person's, and not already on another page. Removed photos are deleted. */
    private void linkPhotos(Long owner, Long entryId, List<Item> items) {
        Set<Long> ids = new HashSet<>();
        for (Item i : items) if (i.imageId() != null) ids.add(i.imageId());
        if (!ids.isEmpty()) {
            List<JournalImageRepository.Ref> refs = images.refs(owner, ids);
            boolean ok = refs.size() == ids.size()
                    && refs.stream().allMatch(r -> r.getEntryId() == null || r.getEntryId().equals(entryId));
            if (!ok) throw bad("A photo on this page could not be found. Please add it again.");
            images.attach(owner, entryId, ids);
            images.deleteUnused(owner, entryId, ids);
        } else {
            images.deleteForEntry(owner, entryId);
        }
    }

    private List<Item> items(JournalEntry e) {
        try {
            return json.readValue(e.getItems(), new TypeReference<List<Item>>() { });
        } catch (JsonProcessingException ex) {
            return List.of();
        }
    }

    private Full full(JournalEntry e) {
        return new Full(e.getId(), e.getDate(), e.getTitle(), e.getBody(), e.getPaper(), items(e),
                e.getCreatedAt(), e.getUpdatedAt());
    }

    private Summary summary(JournalEntry e) {
        List<Item> items = items(e);
        String body = e.getBody().strip().replaceAll("\\s+", " ");
        String preview = body.length() > 160 ? body.substring(0, 160).strip() + "…" : body;
        List<String> stickers = items.stream().filter(i -> i.key() != null).map(Item::key).distinct().limit(4).toList();
        List<Long> photoIds = items.stream().map(Item::imageId).filter(Objects::nonNull).toList();
        return new Summary(e.getId(), e.getDate(), e.getTitle(), preview, e.getPaper(), stickers,
                photoIds.isEmpty() ? null : photoIds.get(0), photoIds.size(), e.getUpdatedAt());
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : lo;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    // ------------------------------------------------------------------ errors as {"message": "..."}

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

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> tooBig(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("message", "This photo is too big (max 1.5 MB)."));
    }
}

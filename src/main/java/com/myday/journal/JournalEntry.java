package com.myday.journal;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One journal page: handwritten-style text plus stickers and photos placed on it.
 * The stickers and photos are kept as a small JSON list in "items" (see JournalController.Item).
 */
@Entity
@Table(name = "journal_entries", indexes = {
        @Index(name = "idx_journal_owner_date", columnList = "owner_id, journal_date")
})
public class JournalEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "journal_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, length = 80)
    private String title = "";

    @Column(nullable = false, length = 10000)
    private String body = "";

    /** JSON: [{"type":"sticker","key":"cat-read","x":0.5,"y":0.3,"w":0.25,"r":-8}, {"type":"photo","imageId":7,...}] */
    @Column(nullable = false, length = 20000)
    private String items = "[]";

    @Column(nullable = false, length = 10)
    private String paper = "grid";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected JournalEntry() {
    }

    public JournalEntry(Long ownerId) {
        this.ownerId = ownerId;
    }

    public Long getId() { return id; }
    public Long getOwnerId() { return ownerId; }
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
    public String getItems() { return items; }
    public void setItems(String items) { this.items = items; }
    public String getPaper() { return paper; }
    public void setPaper(String paper) { this.paper = paper; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch() { this.updatedAt = Instant.now(); }
}

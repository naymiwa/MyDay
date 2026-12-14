package com.myday.journal;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A photo someone added to a journal page. Stored in the database (not on disk), because the
 * server's disk on Render is wiped on every deploy. The page shrinks photos before uploading.
 */
@Entity
@Table(name = "journal_images", indexes = {
        @Index(name = "idx_journal_images_owner", columnList = "owner_id"),
        @Index(name = "idx_journal_images_entry", columnList = "entry_id")
})
public class JournalImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    /** The page it belongs to; null right after upload, until that page is saved. */
    @Column(name = "entry_id")
    private Long entryId;

    @Column(name = "content_type", nullable = false, length = 20)
    private String contentType;

    @Column(nullable = false)
    private int size;

    /** "bytea": the binary type of PostgreSQL (H2 knows it too). */
    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] data;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected JournalImage() {
    }

    public JournalImage(Long ownerId, String contentType, byte[] data) {
        this.ownerId = ownerId;
        this.contentType = contentType;
        this.data = data;
        this.size = data.length;
    }

    public Long getId() { return id; }
    public Long getOwnerId() { return ownerId; }
    public Long getEntryId() { return entryId; }
    public void setEntryId(Long entryId) { this.entryId = entryId; }
    public String getContentType() { return contentType; }
    public int getSize() { return size; }
    public byte[] getData() { return data; }
    public Instant getCreatedAt() { return createdAt; }
}

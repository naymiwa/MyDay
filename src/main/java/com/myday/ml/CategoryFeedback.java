package com.myday.ml;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * One correction from a user: "this title belongs in this category".
 * Saved in the "category_feedback" table and used only for that user's own suggestions.
 */
@Entity
@Table(name = "category_feedback", indexes = {
        @Index(name = "idx_category_feedback_owner", columnList = "owner_id")
})
public class CategoryFeedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(nullable = false, length = 80)
    private String title;

    /** The title without capitals, accents or punctuation: one correction per title per person. */
    @Column(name = "title_key", nullable = false, length = 200)
    private String titleKey;

    @Column(nullable = false, length = 20)
    private String cat;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected CategoryFeedback() {
    }

    public CategoryFeedback(Long ownerId, String title, String titleKey, String cat) {
        this.ownerId = ownerId;
        this.title = title;
        this.titleKey = titleKey;
        this.cat = cat;
    }

    public Long getId() { return id; }
    public Long getOwnerId() { return ownerId; }
    public String getTitle() { return title; }
    public String getTitleKey() { return titleKey; }
    public String getCat() { return cat; }
    public Instant getCreatedAt() { return createdAt; }
}

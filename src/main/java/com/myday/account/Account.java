package com.myday.account;

import jakarta.persistence.*;

import java.time.Instant;

/** A MyDay account. The password is never stored, only its BCrypt hash. */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Saved in lower case, so "Ana@Mail.com" and "ana@mail.com" are the same account. */
    @Column(nullable = false, unique = true, length = 120)
    private String email;

    @Column(nullable = false, length = 40)
    private String name;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** Chosen profile picture (bunny, bear, squirrel, cat, chef, bow), or null for the initial letter. */
    @Column(length = 20)
    private String avatar;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Account() {
    }

    public Account(String email, String name, String passwordHash) {
        this.email = email;
        this.name = name;
        this.passwordHash = passwordHash;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getName() { return name; }
    public String getPasswordHash() { return passwordHash; }
    public Instant getCreatedAt() { return createdAt; }
    public String getAvatar() { return avatar; }
    public void setAvatar(String avatar) { this.avatar = avatar; }
}

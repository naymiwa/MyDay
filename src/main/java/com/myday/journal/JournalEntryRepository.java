package com.myday.journal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    List<JournalEntry> findByOwnerIdOrderByDateDescCreatedAtDesc(Long ownerId);

    Optional<JournalEntry> findByIdAndOwnerId(Long id, Long ownerId);
}

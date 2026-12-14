package com.myday.journal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface JournalImageRepository extends JpaRepository<JournalImage, Long> {

    Optional<JournalImage> findByIdAndOwnerId(Long id, Long ownerId);

    /** Total bytes of photos one person has stored (for the storage limit). */
    @Query("select coalesce(sum(i.size), 0) from JournalImage i where i.ownerId = :owner")
    long totalBytes(@Param("owner") Long ownerId);

    /** Ids and owners only, so checking a page's photos never loads the photo bytes. */
    @Query("select i.id as id, i.entryId as entryId from JournalImage i where i.ownerId = :owner and i.id in :ids")
    List<Ref> refs(@Param("owner") Long ownerId, @Param("ids") Collection<Long> ids);

    interface Ref {
        Long getId();
        Long getEntryId();
    }

    @Modifying
    @Query("update JournalImage i set i.entryId = :entry where i.ownerId = :owner and i.id in :ids")
    int attach(@Param("owner") Long ownerId, @Param("entry") Long entryId, @Param("ids") Collection<Long> ids);

    /** Removes this page's photos that are no longer on it. */
    @Modifying
    @Query("delete from JournalImage i where i.ownerId = :owner and i.entryId = :entry and i.id not in :keep")
    int deleteUnused(@Param("owner") Long ownerId, @Param("entry") Long entryId, @Param("keep") Collection<Long> keep);

    @Modifying
    @Query("delete from JournalImage i where i.ownerId = :owner and i.entryId = :entry")
    int deleteForEntry(@Param("owner") Long ownerId, @Param("entry") Long entryId);

    /** Photos uploaded but never saved on a page (the person closed the editor). */
    @Modifying
    @Query("delete from JournalImage i where i.ownerId = :owner and i.entryId is null and i.createdAt < :before")
    int deleteOrphans(@Param("owner") Long ownerId, @Param("before") Instant before);
}

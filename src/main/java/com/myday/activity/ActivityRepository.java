package com.myday.activity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Reads and saves activities in the database (Spring Data JPA writes the SQL).
 * Every method takes the owner's id, so one account can never see another's activities.
 */
public interface ActivityRepository extends JpaRepository<Activity, Long> {

    List<Activity> findByOwnerIdOrderByDateAscStartAsc(Long ownerId);

    List<Activity> findByOwnerIdAndDateOrderByStartAsc(Long ownerId, LocalDate date);

    List<Activity> findByOwnerIdAndDateBetweenOrderByDateAscStartAsc(Long ownerId, LocalDate from, LocalDate to);

    Optional<Activity> findByIdAndOwnerId(Long id, Long ownerId);

    List<Activity> findByOwnerIdAndSeriesId(Long ownerId, String seriesId);
}

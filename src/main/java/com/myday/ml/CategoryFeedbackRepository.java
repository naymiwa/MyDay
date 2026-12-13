package com.myday.ml;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Every method takes the owner's id, so corrections never leak from one account to another. */
public interface CategoryFeedbackRepository extends JpaRepository<CategoryFeedback, Long> {

    /** The newest corrections first. */
    List<CategoryFeedback> findTop300ByOwnerIdOrderByIdDesc(Long ownerId);

    List<CategoryFeedback> findByOwnerIdOrderByIdAsc(Long ownerId, Pageable page);

    long countByOwnerId(Long ownerId);

    @Transactional
    void deleteByOwnerIdAndTitleKey(Long ownerId, String titleKey);
}

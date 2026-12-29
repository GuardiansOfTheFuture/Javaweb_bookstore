package com.bookstore.repository;

import com.bookstore.domain.FaqEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FaqRepository extends JpaRepository<FaqEntity, String> {
    /** Retrieval reads only enabled rows in display order; ties keep stable sort order. */
    List<FaqEntity> findByEnabledTrueOrderBySortOrderAscCreatedAtAscIdAsc();

    /** Admin listing includes disabled rows so they can be re-enabled or edited. */
    List<FaqEntity> findAllByOrderBySortOrderAscCreatedAtAscIdAsc();

    /** Enabled FAQ row count for the admin knowledge overview card. */
    long countByEnabledTrue();
}

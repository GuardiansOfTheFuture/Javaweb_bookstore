package com.bookstore.repository;

import com.bookstore.domain.AiConversationEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiConversationRepository extends JpaRepository<AiConversationEntity, String> {
    List<AiConversationEntity> findByOwnerKeyOrderByUpdatedAtDesc(String ownerKey, Pageable pageable);

    Optional<AiConversationEntity> findByIdAndOwnerKey(String id, String ownerKey);

    long countByOwnerKey(String ownerKey);
}

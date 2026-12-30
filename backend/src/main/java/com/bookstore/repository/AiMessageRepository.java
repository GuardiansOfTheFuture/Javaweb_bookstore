package com.bookstore.repository;

import com.bookstore.domain.AiMessageEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AiMessageRepository extends JpaRepository<AiMessageEntity, String> {
    List<AiMessageEntity> findByConversationIdOrderByCreatedAtAscIdAsc(String conversationId);

    @Modifying
    @Query("delete from AiMessageEntity m where m.conversationId = :conversationId")
    int deleteByConversationId(@Param("conversationId") String conversationId);
}

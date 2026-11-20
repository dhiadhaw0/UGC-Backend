package com.yougc.repository;

import com.yougc.entity.Message;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    Page<Message> findByConversationId(UUID conversationId, Pageable pageable);

    Optional<Message> findByStorageKey(String storageKey);

    Optional<Message> findFirstByConversationIdOrderByCreatedAtDescIdDesc(UUID conversationId);

    /** Messages des autres arrivés après {@code since} (les messages SYSTEM comptent). */
    @Query("select count(m) from Message m where m.conversationId = :conversationId and m.createdAt > :since "
            + "and (m.senderId is null or m.senderId <> :userId)")
    long countUnread(@Param("conversationId") UUID conversationId, @Param("userId") UUID userId,
                     @Param("since") Instant since);
}

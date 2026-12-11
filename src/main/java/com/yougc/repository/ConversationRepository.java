package com.yougc.repository;

import com.yougc.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    Optional<Conversation> findByBookingId(UUID bookingId);

    Optional<Conversation> findByUgcCampaignId(UUID ugcCampaignId);

    Optional<Conversation> findByQuoteId(UUID quoteId);

    @Query("select c from Conversation c where c.id in "
            + "(select p.conversationId from ConversationParticipant p where p.userId = :userId) order by c.createdAt desc")
    List<Conversation> findOfParticipant(@Param("userId") UUID userId);
}

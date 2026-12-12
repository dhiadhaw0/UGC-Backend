package com.yougc.repository;

import com.yougc.entity.SupportMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SupportMessageRepository extends JpaRepository<SupportMessage, UUID> {

    List<SupportMessage> findByTicketIdOrderByCreatedAtAscIdAsc(UUID ticketId);

    long countByTicketId(UUID ticketId);
}

package com.yougc.repository;

import com.yougc.entity.BookingContract;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingContractRepository extends JpaRepository<BookingContract, UUID> {

    List<BookingContract> findByBookingIdOrderByCreatedAtDesc(UUID bookingId);

    List<BookingContract> findByBookingIdAndCreatorIdOrderByCreatedAtDesc(UUID bookingId, UUID creatorId);

    Optional<BookingContract> findByIdAndBookingId(UUID id, UUID bookingId);

    long countByBookingIdAndCreatorId(UUID bookingId, UUID creatorId);
}

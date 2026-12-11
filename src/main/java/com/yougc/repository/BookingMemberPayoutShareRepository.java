package com.yougc.repository;

import com.yougc.entity.BookingMemberPayoutShare;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BookingMemberPayoutShareRepository extends JpaRepository<BookingMemberPayoutShare, UUID> {

    List<BookingMemberPayoutShare> findByBookingMemberId(UUID bookingMemberId);
}

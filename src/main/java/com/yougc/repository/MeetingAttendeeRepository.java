package com.yougc.repository;

import com.yougc.entity.MeetingAttendee;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeetingAttendeeRepository extends JpaRepository<MeetingAttendee, UUID> {

    List<MeetingAttendee> findByMeetingId(UUID meetingId);

    List<MeetingAttendee> findByMeetingIdIn(Collection<UUID> meetingIds);

    Optional<MeetingAttendee> findByMeetingIdAndUserId(UUID meetingId, UUID userId);

    /** Parmi {@code userIds}, ceux qui ont déjà un autre rendez-vous prévu (non refusé) qui chevauche {@code [start, end)}. */
    @org.springframework.data.jpa.repository.Query(value = "select distinct a.user_id from meeting_attendees a "
            + "join project_meetings m on m.id = a.meeting_id where a.deleted_at is null and m.deleted_at is null "
            + "and a.user_id in (:userIds) and m.id <> :excludeId and m.status = 'SCHEDULED' and a.response <> 'DECLINED' "
            + "and m.starts_at < :end and m.starts_at + (m.duration_minutes * interval '1 minute') > :start", nativeQuery = true)
    List<UUID> busyUsers(@org.springframework.data.repository.query.Param("userIds") Collection<UUID> userIds,
                         @org.springframework.data.repository.query.Param("excludeId") UUID excludeId,
                         @org.springframework.data.repository.query.Param("start") java.time.Instant start,
                         @org.springframework.data.repository.query.Param("end") java.time.Instant end);

    List<MeetingAttendee> findByUserIdAndMeetingIdIn(UUID userId, Collection<UUID> meetingIds);
}

package com.eventticketing;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SeatRepository {
    private final JdbcClient jdbc;

    SeatRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<SeatAvailability> findAvailability(String eventId) {
        return jdbc.sql("""
                SELECT seat_label,
                       CASE
                           WHEN booked_by IS NOT NULL THEN 'BOOKED'
                           WHEN hold_expires_at > statement_timestamp() THEN 'HELD'
                           ELSE 'AVAILABLE'
                       END AS status
                FROM seats
                WHERE event_id = :eventId
                ORDER BY seat_label
                """)
                .param("eventId", eventId)
                .query((row, rowNumber) -> new SeatAvailability(
                        row.getString("seat_label"), row.getString("status")))
                .list();
    }

    Optional<Hold> tryHold(String eventId, String seatLabel, String customerId) {
        // Check availability and claim the seat in the same statement.
        return jdbc.sql("""
                UPDATE seats
                SET held_by = :customerId,
                    hold_id = gen_random_uuid(),
                    hold_expires_at = clock_timestamp() + interval '30 seconds'
                WHERE event_id = :eventId
                  AND seat_label = :seatLabel
                  AND booked_by IS NULL
                  AND (held_by IS NULL OR hold_expires_at <= clock_timestamp())
                RETURNING hold_id, hold_expires_at
                """)
                .param("customerId", customerId)
                .param("eventId", eventId)
                .param("seatLabel", seatLabel)
                .query((row, rowNumber) -> new Hold(
                        row.getObject("hold_id", UUID.class),
                        row.getObject("hold_expires_at", OffsetDateTime.class)))
                .optional();
    }

    boolean tryConfirm(String eventId, String seatLabel, String customerId, UUID holdId) {
        // Book the seat and clear the hold together, while the hold is still valid.
        int updatedRows = jdbc.sql("""
                UPDATE seats
                SET booked_by = held_by,
                    held_by = NULL,
                    hold_id = NULL,
                    hold_expires_at = NULL
                WHERE event_id = :eventId
                  AND seat_label = :seatLabel
                  AND booked_by IS NULL
                  AND held_by = :customerId
                  AND hold_id = :holdId
                  AND hold_expires_at > clock_timestamp()
                """)
                .param("customerId", customerId)
                .param("eventId", eventId)
                .param("seatLabel", seatLabel)
                .param("holdId", holdId)
                .update();
        return updatedRows == 1;
    }

    record SeatAvailability(String seatLabel, String status) {}

    record Hold(UUID id, OffsetDateTime expiresAt) {}
}

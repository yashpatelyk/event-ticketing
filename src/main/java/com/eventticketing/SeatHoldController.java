package com.eventticketing;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class SeatHoldController {
    private final SeatRepository seats;
    private final SeatAvailabilityService availability;

    SeatHoldController(SeatRepository seats, SeatAvailabilityService availability) {
        this.seats = seats;
        this.availability = availability;
    }

    @PostMapping("/events/{eventId}/seats/{seatLabel}/hold")
    @ResponseStatus(HttpStatus.CREATED)
    HoldResponse hold(@PathVariable String eventId, @PathVariable String seatLabel,
                      @RequestBody SeatRequest request) {
        String customerId = requireCustomerId(request.customerId());

        SeatRepository.Hold hold = seats.tryHold(eventId, seatLabel, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Seat unavailable"));
        availability.evict(eventId);
        return new HoldResponse(eventId, seatLabel, customerId, hold.id(), hold.expiresAt());
    }

    @PostMapping("/events/{eventId}/seats/{seatLabel}/confirm")
    BookingResponse confirm(@PathVariable String eventId, @PathVariable String seatLabel,
                            @RequestBody ConfirmRequest request) {
        String customerId = requireCustomerId(request.customerId());
        if (request.holdId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "holdId is required");
        }
        if (!seats.tryConfirm(eventId, seatLabel, customerId, request.holdId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No active hold for this customer");
        }
        availability.evict(eventId);
        return new BookingResponse(eventId, seatLabel, customerId);
    }

    private String requireCustomerId(String customerId) {
        if (customerId == null || customerId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "customerId is required");
        }
        return customerId;
    }

    record SeatRequest(String customerId) {}

    record ConfirmRequest(String customerId, UUID holdId) {}

    record BookingResponse(String eventId, String seatLabel, String bookedBy) {}

    record HoldResponse(String eventId, String seatLabel, String customerId, UUID holdId, OffsetDateTime expiresAt) {}
}

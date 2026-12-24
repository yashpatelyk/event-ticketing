package com.eventticketing;

import java.time.OffsetDateTime;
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

    SeatHoldController(SeatRepository seats) {
        this.seats = seats;
    }

    @PostMapping("/events/{eventId}/seats/{seatLabel}/hold")
    @ResponseStatus(HttpStatus.CREATED)
    HoldResponse hold(@PathVariable String eventId, @PathVariable String seatLabel,
                      @RequestBody SeatRequest request) {
        String customerId = requireCustomerId(request);

        OffsetDateTime expiresAt = seats.tryHold(eventId, seatLabel, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Seat unavailable"));
        return new HoldResponse(eventId, seatLabel, customerId, expiresAt);
    }

    @PostMapping("/events/{eventId}/seats/{seatLabel}/confirm")
    BookingResponse confirm(@PathVariable String eventId, @PathVariable String seatLabel,
                            @RequestBody SeatRequest request) {
        String customerId = requireCustomerId(request);
        if (!seats.tryConfirm(eventId, seatLabel, customerId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No active hold for this customer");
        }
        return new BookingResponse(eventId, seatLabel, customerId);
    }

    private String requireCustomerId(SeatRequest request) {
        if (request.customerId() == null || request.customerId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "customerId is required");
        }
        return request.customerId();
    }

    record SeatRequest(String customerId) {}

    record BookingResponse(String eventId, String seatLabel, String bookedBy) {}

    record HoldResponse(String eventId, String seatLabel, String customerId, OffsetDateTime expiresAt) {}
}

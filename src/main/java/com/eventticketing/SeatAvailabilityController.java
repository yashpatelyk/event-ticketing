package com.eventticketing;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SeatAvailabilityController {
    private final SeatAvailabilityService seats;

    SeatAvailabilityController(SeatAvailabilityService seats) {
        this.seats = seats;
    }

    @GetMapping("/events/{eventId}/seats")
    List<SeatRepository.SeatAvailability> availability(@PathVariable String eventId) {
        return seats.find(eventId);
    }
}

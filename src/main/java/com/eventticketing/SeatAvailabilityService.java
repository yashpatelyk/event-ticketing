package com.eventticketing;

import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
class SeatAvailabilityService {
    private static final Logger log = LoggerFactory.getLogger(SeatAvailabilityService.class);
    private static final Duration CACHE_TTL = Duration.ofSeconds(10);
    private static final TypeReference<List<SeatRepository.SeatAvailability>> SEAT_LIST =
            new TypeReference<>() {};

    private final SeatRepository seats;
    private final StringRedisTemplate cache;
    private final JsonMapper json;
    private final boolean cacheEnabled;

    SeatAvailabilityService(SeatRepository seats, StringRedisTemplate cache, JsonMapper json,
                            @Value("${ticketing.cache.enabled}") boolean cacheEnabled) {
        this.seats = seats;
        this.cache = cache;
        this.json = json;
        this.cacheEnabled = cacheEnabled;
    }

    List<SeatRepository.SeatAvailability> find(String eventId) {
        if (!cacheEnabled) {
            List<SeatRepository.SeatAvailability> availability = seats.findAvailability(eventId);
            log.info("Seat map served from PostgreSQL for event {} (cache disabled)", eventId);
            return availability;
        }

        String key = cacheKey(eventId);
        try {
            String cached = cache.opsForValue().get(key);
            if (cached != null) {
                List<SeatRepository.SeatAvailability> availability = json.readValue(cached, SEAT_LIST);
                log.info("Seat map served from Valkey for event {}", eventId);
                return availability;
            }
        } catch (DataAccessException | JacksonException exception) {
            log.warn("Seat map cache read failed: {}", exception.getClass().getSimpleName());
        }

        List<SeatRepository.SeatAvailability> availability = seats.findAvailability(eventId);
        log.info("Seat map served from PostgreSQL for event {}", eventId);
        try {
            cache.opsForValue().set(key, json.writeValueAsString(availability), CACHE_TTL);
        } catch (DataAccessException | JacksonException exception) {
            log.warn("Seat map cache write failed: {}", exception.getClass().getSimpleName());
        }
        return availability;
    }

    void evict(String eventId) {
        if (!cacheEnabled) {
            return;
        }

        try {
            if (Boolean.TRUE.equals(cache.delete(cacheKey(eventId)))) {
                log.info("Seat map evicted from Valkey for event {}", eventId);
            }
        } catch (DataAccessException exception) {
            log.warn("Seat map cache eviction failed: {}", exception.getClass().getSimpleName());
        }
    }

    private String cacheKey(String eventId) {
        return "ticketing:seat-map:" + eventId;
    }
}

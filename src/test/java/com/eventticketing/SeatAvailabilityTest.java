package com.eventticketing;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SeatAvailabilityTest {
    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Test
    void expiredHoldAppearsAvailableBeforeCleanup() throws Exception {
        jdbc.sql("INSERT INTO events VALUES ('map', 'Seat map event'), ('other', 'Other event')").update();
        jdbc.sql("""
                INSERT INTO seats (event_id, seat_label, held_by, hold_id, hold_expires_at, booked_by)
                VALUES
                    ('map', 'A1', NULL, NULL, NULL, NULL),
                    ('map', 'A2', 'alice', gen_random_uuid(), statement_timestamp() + interval '1 hour', NULL),
                    ('map', 'A3', NULL, NULL, NULL, 'bob'),
                    ('map', 'A4', 'alice', gen_random_uuid(), statement_timestamp() - interval '1 second', NULL),
                    ('other', 'A5', NULL, NULL, NULL, NULL)
                """).update();

        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/events/map/seats"))
                .timeout(Duration.ofSeconds(10))
                .build();
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            var json = new JsonMapper();
            assertThat(json.readTree(response.body())).isEqualTo(json.readTree("""
                    [
                      {"seatLabel":"A1","status":"AVAILABLE"},
                      {"seatLabel":"A2","status":"HELD"},
                      {"seatLabel":"A3","status":"BOOKED"},
                      {"seatLabel":"A4","status":"AVAILABLE"}
                    ]
                    """));
        }
    }
}

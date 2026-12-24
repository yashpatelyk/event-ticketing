package com.eventticketing;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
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
class SeatHoldConcurrencyTest {
    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Test
    void onlyOneCustomerCanHoldTheSameSeat() {
        jdbc.sql("INSERT INTO events (event_id, name) VALUES ('race', 'Race event')").update();
        jdbc.sql("INSERT INTO seats (event_id, seat_label) VALUES ('race', 'A1')").update();

        URI endpoint = URI.create("http://127.0.0.1:" + port + "/events/race/seats/A1/hold");
        Map<String, CompletableFuture<HttpResponse<Void>>> attempts = new LinkedHashMap<>();
        try (HttpClient client = HttpClient.newHttpClient()) {
            // Submit all requests before waiting for any response.
            for (int i = 1; i <= 12; i++) {
                String customer = "customer-" + i;
                HttpRequest request = HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"customerId\":\"%s\"}".formatted(customer)))
                        .build();
                attempts.put(customer, client.sendAsync(request, HttpResponse.BodyHandlers.discarding()));
            }
        }

        var winners = attempts.entrySet().stream()
                .filter(attempt -> attempt.getValue().join().statusCode() == 201)
                .map(Map.Entry::getKey)
                .toList();
        assertThat(winners).hasSize(1);

        String winner = winners.getFirst();
        attempts.forEach((customer, response) -> assertThat(response.join().statusCode())
                .as("HTTP status for %s", customer)
                .isEqualTo(customer.equals(winner) ? 201 : 409));

        String storedHolder = jdbc.sql("""
                SELECT held_by FROM seats WHERE event_id = 'race' AND seat_label = 'A1'
                """).query(String.class).single();
        assertThat(storedHolder).isEqualTo(winner);
    }

    @Test
    void anOlderHoldCannotConfirmAReplacementHoldForTheSameCustomer() throws Exception {
        jdbc.sql("INSERT INTO events (event_id, name) VALUES ('retry', 'Retry event')").update();
        jdbc.sql("INSERT INTO seats (event_id, seat_label) VALUES ('retry', 'A1')").update();

        var json = new JsonMapper();
        try (var client = HttpClient.newHttpClient()) {
            var first = post(client, "hold", """
                    {"customerId":"alice"}
                    """);
            assertThat(first.statusCode()).isEqualTo(201);
            String oldHoldId = json.readTree(first.body()).path("holdId").asText();

            // Expire the first hold without making the test wait 30 seconds.
            jdbc.sql("""
                    UPDATE seats SET hold_expires_at = clock_timestamp() - interval '1 second'
                    WHERE event_id = 'retry' AND seat_label = 'A1'
                    """).update();

            var replacement = post(client, "hold", """
                    {"customerId":"alice"}
                    """);
            assertThat(replacement.statusCode()).isEqualTo(201);
            String newHoldId = json.readTree(replacement.body()).path("holdId").asText();
            assertThat(newHoldId).isNotBlank().isNotEqualTo(oldHoldId);

            String confirmation = """
                    {"customerId":"alice","holdId":"%s"}
                    """;
            assertThat(post(client, "confirm", confirmation.formatted(oldHoldId)).statusCode())
                    .isEqualTo(409);
            assertThat(post(client, "confirm", confirmation.formatted(newHoldId)).statusCode())
                    .isEqualTo(200);
        }
    }

    private HttpResponse<String> post(HttpClient client, String action, String body)
            throws Exception {
        var request = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/events/retry/seats/A1/" + action))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}

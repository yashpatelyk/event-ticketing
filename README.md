# Event Ticketing

A Spring Boot and PostgreSQL lab for concurrent seat reservations.

## Step 1: Database schema

Run from the project root with Docker and a Java 21 JDK. On macOS, select
Java 21 with `export JAVA_HOME="$(/usr/libexec/java_home -v 21)"` if Maven
is picking up another JDK.

```sh
docker compose up -d --wait
./mvnw spring-boot:run
```

Spring Boot connects to PostgreSQL on local port 5433. Flyway applies
`V1__create_events_and_seats.sql` before the API starts on localhost:8080.

In a separate terminal, open PostgreSQL and add a sample seat if you haven't
already:

```sh
docker compose exec postgres psql -U ticketing -d event_ticketing
```

```sql
INSERT INTO events (event_id, name) VALUES ('demo', 'Demo event')
ON CONFLICT DO NOTHING;
INSERT INTO seats (event_id, seat_label) VALUES ('demo', 'A1')
ON CONFLICT DO NOTHING;
SELECT * FROM seats;
```

The primary key pairs the event ID with the seat label, so each event can have
its own A1. A hold needs both a customer and an expiration. A confirmed seat
cannot also have a hold.

## Step 2: Hold a seat

```sh
curl -i -X POST http://localhost:8080/events/demo/seats/A1/hold \
  -H 'Content-Type: application/json' \
  -d '{"customerId":"alice"}'
```

The first request for an available seat returns `201 Created` with a `holdId` and expiration.
Repeat with `"bob"` within 30 seconds to see `409 Conflict`. Retry after expiration
and Bob can claim the seat. This first endpoint also returns 409 for a missing
seat, since the conditional update finds no matching row in either case.

The customer ID is supplied in the request for this local exercise. Stop the app
with Ctrl+C and use `docker compose down` to stop the database. The named volume
keeps its data.

## Step 3: Confirm the hold

Restart the app, take a fresh hold as Alice, and copy its `holdId` into the
confirmation request within 30 seconds.

```sh
curl -i -X POST http://localhost:8080/events/demo/seats/A1/confirm \
  -H 'Content-Type: application/json' \
  -d '{"customerId":"alice","holdId":"REPLACE_WITH_HOLD_UUID"}'
```

A successful confirmation returns `200 OK` with `bookedBy`. A different
customer, an expired hold, or a repeat confirmation gets `409 Conflict`.
Once booked, the seat cannot be held again through the hold endpoint.
Confirmation matches the hold ID as well as the customer and seat. If Alice's
first hold expires and she takes another, the first ID cannot confirm the new
hold. Flyway adds the ID in V2 and preserves existing rows. To try the latest
request format, use a fresh hold so you have the ID returned by the API.

## Step 4: Check competing holds

With Docker running, run `./mvnw test`. Testcontainers starts a disposable
PostgreSQL database and Spring Boot starts the API on a random port. The test
sends 12 requests for seat A1 and checks that one returns 201, the other 11
return 409, and the database records the winning customer.

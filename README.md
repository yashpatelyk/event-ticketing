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

## Step 5: Read seat availability

```sh
curl -s http://localhost:8080/events/demo/seats
```

The API returns the seat labels and their status for that event. PostgreSQL
reports each seat as `BOOKED`, `HELD`, or `AVAILABLE` at the start of the
query. An expired hold appears as available even when the old hold is still
stored. An event with no matching seat rows returns an empty list.

This is a snapshot for displaying the seat map. The hold endpoint still checks
availability in its own update because another customer can claim a seat
between the read and the hold request.

## Step 6: Cache seat maps in Valkey

```sh
docker compose up -d --wait
TICKETING_CACHE_ENABLED=true ./mvnw spring-boot:run
```

On a cache miss, the GET endpoint queries PostgreSQL and stores the JSON in
Valkey for 10 seconds. A cache hit returns that JSON.
If Valkey is unavailable, the GET endpoint falls back to PostgreSQL.
The app terminal logs the source for each seat-map GET:
`Seat map served from PostgreSQL for event demo` or
`Seat map served from Valkey for event demo`.

```sh
curl -s http://localhost:8080/events/demo/seats
docker compose exec valkey valkey-cli GET ticketing:seat-map:demo
docker compose exec valkey valkey-cli TTL ticketing:seat-map:demo
```

After a successful hold or confirmation, the app deletes that event's cached
map. Try a GET, take a hold, then immediately GET again. The logs should show
eviction followed by a read from PostgreSQL. A rejected hold or confirmation
leaves the cache alone. The 10-second TTL still helps when a hold expires on
its own or when a read overlaps a write. If eviction fails, the app logs a
warning and the database change stands. The hold and confirmation endpoints
always use PostgreSQL.
The cache is opt-in, so an ordinary `./mvnw spring-boot:run` still reads directly
from PostgreSQL.

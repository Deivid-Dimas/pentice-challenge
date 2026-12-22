# Booking Confirmation Delivery

Creates a booking, generates a unique 5-character confirmation code and delivers it **out-of-band**
to a simulated guest device, retrying until the device acknowledges it. No database: memory plus an
append-only file. Java 21, Spring Boot 3.5, Maven.

## HOW TO RUN

Requirements: JDK 21, or Docker.

```bash
./mvnw spring-boot:run        # http://localhost:3000, stop with Ctrl+C
docker compose up --build     # alternative, with Docker running
```

Configuration: `PORT` (3000), `BOOKINGS_FILE` (`data/bookings.ndjson`) and `booking.delivery.*` in
`application.yml`.

| Method | Path | Result |
|---|---|---|
| POST | `/bookings` | 201 new, 200 repeated `reservationId`, 400 invalid |
| GET | `/{code}` | 200 booking details, 404 unknown |
| POST | `/confirmations/{code}/ack` | 204, 404 unknown |
| GET / PUT | `/simulator` | Inspect or inject guest faults |
| GET | `/actuator/health`, `/actuator/metrics`, `/actuator/prometheus` | Operations |

Try an unreachable guest:

```bash
curl -X PUT localhost:3000/simulator -H 'Content-Type: application/json' \
  -d '{"offlineAttempts":3,"lostAcks":0}'
curl -i -X POST localhost:3000/bookings -H 'Content-Type: application/json' \
  -d '{"reservationId":"R123","guest":"ana@example.com"}'
# about 15 seconds later the code is in the guest inbox
curl localhost:3000/simulator
curl localhost:3000/<code>
```

Use `"lostAcks":2` to see resends that the device ignores as duplicates.

Tests:

```bash
./mvnw clean test     # JUnit tests
./run-tests.sh        # JUnit, end-to-end and Docker; writes test-results.json (needs Python 3.8+)
```

See [docs/TESTING.md](docs/TESTING.md), [docs/architecture.md](docs/architecture.md) and the
[architecture PDF](docs/Pentice_Booking_Architecture.pdf).

## ASSUMPTIONS

### About the problem

- The guest channel and device are simulated in the same process. Nothing leaves the application.
- `POST /bookings` never returns the code, including for a repeated request.
- `reservationId` identifies a booking. A repeat with a different guest keeps the original.
- "Never receive the same confirmation twice" is met on the device: delivery is at-least-once, and
  the device ignores codes it has already processed and acknowledges them again.
- Retries have no attempt limit, because the confirmation must eventually arrive.
- A single application instance owns the data file.
- Spring Boot 3.5.16 satisfies the 3.x target; it is the last open-source 3.5 release.

### Design decisions

- **Persist, then publish.** A booking is flushed to disk before it is visible or delivered.
- **Append-only NDJSON.** Last line per reservation wins; a half-written last line is dropped on load.
- **One `ReentrantLock` for writes** covers idempotency, code uniqueness and the ACK/retry race, and
  avoids the pinning that `synchronized` causes on Java 21. File I/O still occupies the carrier
  thread: it is asynchronous for the caller, not non-blocking.
- **Virtual threads** run I/O; one scheduler thread only keeps time.
- **Backoff** is exponential with jitter, capped at 60 s, after a 2 s ACK timeout.
- **Repository factory** allows another storage behind `BookingRepository`.

## NOT BUILT

- React UI.
- Database, message broker or cache. The scaled-out design is a proposal only.
- Real push, email or SMS delivery.
- Authentication and TLS. `GET /{code}`, the ACK endpoint and `/simulator` are open, and `GET`
  returns the guest contact.
- Support for several instances.
- Log file compaction and code expiry.
- Persistent deduplication on the device: after a restart with a pending ACK, the message shows again.
- Masking of confirmation codes in logs.
- Persistence of metrics and correlation ids across restarts.
- Load or performance tests.

## AI LOG

AI (Claude) was used heavily.

| Step | What the AI did | What I did |
|---|---|---|
| Specification | Followed it phase by phase | Wrote the requirements and the phase plan |
| Phases 1 to 3 | Generated persistence, API, delivery and simulator | Ran the app and the online, offline, lost ACK and restart scenarios |
| Phases 4, 5 and 7 | Generated tests, metrics, Docker files, documentation and test runner | Ran the app with the new configuration |

- The AI could not download Spring, so it did not compile the web layer or run the JUnit tests. It
  checked the core logic with stand-ins, and the test runner against a fake application.
- The AI departed from my prompt in one point: a repeated POST does not return the code, because the
  challenge requires the code to travel out-of-band.

## TIME SPENT

Total: _TODO_ (challenge limit: 4 hours).

| Activity | Time |
|---|---|
| Core (phases 1 to 3) | _TODO_ |
| Extras (tests, observability, Docker, documentation) | _TODO_ |

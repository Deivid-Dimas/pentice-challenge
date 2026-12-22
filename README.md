# Booking Confirmation Delivery

Creates a booking, generates a unique 5-character code and delivers it **out-of-band** to a simulated
guest device, retrying until the device acknowledges it. No database: memory plus an append-only file.

## Quick start

```bash
./mvnw spring-boot:run          # Java 21, port 3000
./mvnw test
docker compose up --build       # or run it in a container
```

## API

| Method | Path | Result |
|---|---|---|
| POST | `/bookings` | 201 new, 200 repeated `reservationId`, 400 invalid |
| GET | `/{code}` | 200 booking details, 404 unknown |
| POST | `/confirmations/{code}/ack` | 204, 404 unknown |
| GET / PUT | `/simulator` | Inspect or inject guest faults |
| GET | `/actuator/health`, `/actuator/metrics`, `/actuator/prometheus` | Operations |

```bash
curl -i -X POST localhost:3000/bookings -H 'Content-Type: application/json' \
  -d '{"reservationId":"R123","guest":"ana@example.com"}'

# guest offline for 3 attempts / lose the next 2 ACKs
curl -X PUT localhost:3000/simulator -H 'Content-Type: application/json' \
  -d '{"offlineAttempts":3,"lostAcks":0}'
curl -X PUT localhost:3000/simulator -H 'Content-Type: application/json' \
  -d '{"offlineAttempts":0,"lostAcks":2}'

curl localhost:3000/simulator          # inbox holds the delivered codes
curl localhost:3000/<code>
curl localhost:3000/actuator/metrics/bookings.created
```

## Design decisions

- **Out-of-band delivery.** `POST /bookings` never returns the code. A repeated request returns the
  same booking, still without the code.
- **Persist, then publish.** A booking is flushed to disk before it is visible or delivered.
- **Append-only NDJSON.** Last line per reservation wins; a half-written last line is dropped on load.
- **One `ReentrantLock` for writes.** Covers idempotency, code uniqueness and the ACK/retry race.
  `ReentrantLock` avoids the monitor pinning that `synchronized` causes on Java 21. File I/O still
  occupies the carrier thread: this is asynchronous for the caller, not non-blocking I/O.
- **Virtual threads** run I/O; a single scheduler thread only keeps time.
- **Retries** wait for the ACK timeout plus exponential backoff with jitter (capped at 60 s), with no
  attempt limit, because the confirmation must eventually arrive.
- **At-least-once delivery, shown once.** The network may carry duplicates; the device ignores codes
  it has already processed and ACKs them again.
- **Repository factory.** Another storage can be added behind `BookingRepository`.

## Observability

Counters: `bookings.created`, `deliveries.attempts`, `deliveries.acknowledged`, `deliveries.retries`.
Prometheus renames meters and treats some suffixes (such as `_created`) as reserved, so check the
exposed names at `/actuator/prometheus`. Logs are JSON (Logstash format) with `correlationId`,
`reservationId` and `confirmationCode`. The correlation id is not persisted: deliveries resumed
after a restart get a new one. Counters reset on restart.

## Assumptions and limitations

- Single instance. Two instances sharing the file would break uniqueness.
- The device's deduplication set is in memory. A real device must persist it, otherwise a restart
  with a pending ACK shows the message again.
- No authentication: `GET /{code}`, the ACK endpoint and `/simulator` are open, and `GET` returns the
  guest contact. A 5-character code is not a secret strong enough for production.
- Confirmation codes appear in logs.
- The log file is never compacted.
- A repeated `reservationId` with a different guest keeps the original.
- Spring Boot 3.5.16 satisfies the 3.x target; it is the last open-source 3.5 release.

## Process

AI assistance was used to generate code and documentation; I reviewed and own the result.
Time spent: _TODO_.

See [docs/architecture.md](docs/architecture.md) for the current and target architectures.

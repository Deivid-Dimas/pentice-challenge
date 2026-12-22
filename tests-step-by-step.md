# Tests: Booking Confirmation Delivery

## 1. Current status

| ID | Test | Type | Status |
|---|---|---|---|
| M1 | Guest online | Manual | ✅ Run (Phase 3) |
| M2 | Guest offline, then reconnects | Manual | ✅ Run (Phase 3) |
| M3 | Lost ACK and deduplication | Manual | ✅ Run (Phase 3) |
| M4 | Manual ACK | Manual | ⏳ Pending |
| M5 | Recovery after restart | Manual | ✅ Run (Phase 3) |
| M6 | Repeated POST (idempotency) | Manual | ✅ Run, HTTP 200 status not captured |
| M7 | Validation (400) | Manual | ✅ Run |
| M8 | Unknown code (404) | Manual | ✅ Run |
| M9 | Observability | Manual | ⏳ Pending |
| M10 | Docker | Manual | ⏳ Pending |
| A1 to A9 | Automated tests | JUnit 5 | ⏳ Not yet run with Maven |

The manual tests marked as run were executed against the Phase 3 code. Repeat them, because Phases 4
and 5 changed the service, the retry worker, the simulator and the ACK handling.

## 2. Automated tests

```bash
./mvnw clean test                                   # all
./mvnw test -Dtest=DeliveryWorkerTest               # one class
./mvnw test -Dtest='BookingApiTest#rejectsBlankFields'   # one method
```

Requirements: JDK 21 and access to Maven Central. Each test uses a temporary directory, so `data/` is
not touched. Expected result: `BUILD SUCCESS` with 9 tests, 0 failures and 0 errors. Reports are
written to `target/surefire-reports/`.

### AsyncFileBookingRepositoryTest

**A1. `concurrentCreatesAreIdempotentUniqueAndSurviveRestart`**

- **Flow:** runs 200 concurrent creations over 50 `reservationId` values, appends an incomplete line
  to the file (simulated crash) and loads a new repository.
- **Expected:** 50 bookings created, 50 distinct 5-character codes, 50 recovered, and a file with 50
  lines without the incomplete record.

### CodeCollisionTest

**A2. `drawsAgainWhenTheCodeIsTaken`**

- **Flow:** forces the generator to return `aaaaa`, `aaaaa`, `bbbbb` and creates two bookings.
- **Expected:** the second booking gets `bbbbb`.

### DeliveryWorkerTest

Uses the real repository and simulator with short timings (ACK 300 ms, backoff 20 to 100 ms).

**A3. `retriesUntilTheGuestComesBackOnline`**

- **Flow:** 3 sends fail, then the guest comes online.
- **Expected:** `ACKNOWLEDGED`, 4 attempts, 3 retries in the metric and 1 message in the inbox.

**A4. `lostAcksCauseResendsButTheGuestSeesOneMessage`**

- **Flow:** the message arrives, but the first 2 ACKs are lost.
- **Expected:** `ACKNOWLEDGED`, 3 attempts, 1 message, 2 ignored duplicates and 1 counted ACK.

**A5. `resumesPendingBookingsAfterRestart`**

- **Flow:** stores a booking without delivering it, rebuilds the components over the same file and
  runs recovery.
- **Expected:** the booking ends up `ACKNOWLEDGED`.

### BookingApiTest

Starts the full Spring context and uses MockMvc.

**A6. `createsOnceDeliversOutOfBandAndResolvesTheCode`**

- **Flow:** creates `R100`, repeats the POST, waits for delivery, looks up the code and sends the ACK.
- **Expected:** 201 without `confirmationCode`, then 200, a single message, GET 200 and ACK 204.

**A7. `rejectsBlankFields`**

- **Flow:** POST with an empty `reservationId`.
- **Expected:** 400.

**A8. `unknownCodeIsNotFound`**

- **Flow:** GET and ACK on a code that does not exist.
- **Expected:** 404 for both.

**A9. `healthIsExposed`**

- **Flow:** GET `/actuator/health`.
- **Expected:** 200.

## 3. Manual tests

### Setup

```bash
rm -rf data            # deletes previous bookings
./mvnw spring-boot:run
```

In a second terminal, inside the project folder:

```bash
# fallas <failed_sends> <lost_acks>
fallas() { curl -s -X PUT localhost:3000/simulator -H 'Content-Type: application/json' \
  -d "{\"offlineAttempts\":$1,\"lostAcks\":$2}"; echo; }
reservar() { curl -s -i -X POST localhost:3000/bookings -H 'Content-Type: application/json' \
  -d "{\"reservationId\":\"$1\",\"guest\":\"ana@example.com\"}"; echo; }
estado() { curl -s localhost:3000/simulator; echo; }
```

Faults are global, so run one scenario at a time. Each booking's code appears in `estado` (once
delivered) or in `data/bookings.ndjson`. Replace `CODE` with that value. The helper functions are
`fallas` (inject faults), `reservar` (create a booking) and `estado` (simulator state).

### M1. Guest online

```bash
fallas 0 0; reservar R1; sleep 3; estado
curl -i localhost:3000/CODE
```

- **Flow:** POST, persistence, immediate delivery and ACK from the simulator.
- **Expected:** 201, `R1` in `inbox` and `ACKNOWLEDGED` with 1 attempt.
- **Observed:** as expected, ACK after 0.016 s.

### M2. Guest offline, then reconnects

```bash
fallas 3 0; reservar R2; sleep 15; estado
curl -i localhost:3000/CODE
```

- **Flow:** 3 sends fail, the worker retries with backoff and the fourth one arrives.
- **Expected:** `ACKNOWLEDGED` with 4 attempts and `R2` only once.
- **Observed:** as expected, ACK after 12.3 s.

### M3. Lost ACK

```bash
fallas 0 2; reservar R3; sleep 9; estado
curl -i localhost:3000/CODE
```

- **Flow:** the guest receives the message, 2 ACKs are lost, the server resends and the device
  discards the copies.
- **Expected:** 3 attempts, `duplicatesIgnored` grows by 2 and `R3` appears only once.
- **Observed:** as expected, ACK after 6.6 s.

### M4. Manual ACK

```bash
fallas 1000 0; reservar R4
grep R4 data/bookings.ndjson | tail -1
curl -i -X POST localhost:3000/confirmations/CODE/ack
curl -i localhost:3000/CODE
fallas 0 0
```

- **Flow:** every send fails and the ACK is posted by hand, as the device would do.
- **Expected:** 204, then `ACKNOWLEDGED`. Retries stop.

### M5. Recovery after restart

```bash
fallas 1000 0; reservar R5
# Stop the application with Ctrl+C and start it again WITHOUT deleting data/
estado
```

- **Flow:** the booking stays pending on disk and the worker resumes it on startup. Simulator faults
  reset to zero.
- **Expected:** `R5` in `inbox` and `ACKNOWLEDGED`, with the attempt counter carried over.
- **Observed:** 8 failed attempts before the restart and success on the ninth.

### M6. Repeated POST

```bash
reservar R1
```

- **Flow:** an existing booking is sent again.
- **Expected:** 200, same creation date, no new log line and no new delivery.

### M7. Validation

```bash
reservar ""
```

- **Expected:** 400 with a `ProblemDetail`: `reservationId must not be blank`.

### M8. Unknown code

```bash
curl -i localhost:3000/zzzzz
```

- **Expected:** 404 with a `ProblemDetail`.

### M9. Observability

```bash
curl -i localhost:3000/actuator/health
curl -s localhost:3000/actuator/metrics/bookings.created
curl -s localhost:3000/actuator/prometheus | grep -E 'bookings|deliveries'
curl -i -H 'X-Correlation-Id: test-123' localhost:3000/zzzzz
```

- **Expected:** health `UP`, counters above zero after M1 to M3, JSON logs with `reservationId` and
  the `X-Correlation-Id: test-123` header in the response.

### M10. Docker

Stop the local application first, because it uses the same port.

```bash
docker compose up --build -d
docker compose ps
curl -i localhost:3000/actuator/health
docker compose down
```

- **Expected:** the container becomes `healthy` and health returns `UP`. Data is kept in the
  `booking-data` volume (`docker compose down -v` deletes it).

## 4. Not covered

- API load or performance (no TPS has been measured).
- Disk write failures (503 response).
- Several instances over the same file.
- Device deduplication after a restart with a pending ACK.
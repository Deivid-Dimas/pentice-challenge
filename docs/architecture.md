# Booking Confirmation Delivery: Architecture

## 1. Current architecture (self-contained MVP)

One Spring Boot process. The request thread never waits for the guest.

<!-- diagram:current -->

Flow: the API stores the booking as pending, then publishes an event. The retry worker sends the code
through the channel and keeps retrying until the guest device acknowledges it. On startup the worker
resumes every booking without an ACK.

## 2. Target architecture for 100,000 transactions per minute

100,000 per minute is about 1,667 per second. This design assumes a 3x peak (about 5,000 per second).
It is a proposal: none of it has been built or load tested.

<!-- diagram:target -->

| Component | Responsibility |
|---|---|
| API Gateway | Authentication, rate limiting, routing, TLS |
| Booking Service | Stateless; writes booking and outbox row in one transaction |
| Distributed database | Source of truth; unique constraints on reservationId and code |
| Transactional Outbox | A relay publishes committed rows to Kafka, so no event is lost |
| Kafka | Keyed by reservationId, which keeps order per booking |
| Redis Cluster | Read cache for GET by code, idempotency keys, pre-generated code pool |
| Notification workers | Send through push, email or SMS providers |
| Retry workers | Delayed retries using tiered retry topics or a due-time table |
| Dead letter queue | Parks messages after many failures for alerting and replay, never discards |
| Grafana | Latency, throughput, consumer lag, age of oldest pending delivery |
| Splunk | Central structured logs, correlation across services, alerts |

## 3. Key risks and decisions

- **Code space.** Five characters over 62 symbols give 916,132,832 codes. At a sustained 1,667 new
  bookings per second they run out in about 6.4 days. Before scaling, either make codes longer or
  expire and reuse them. Both change the current requirement and need a product decision.
- **Delivery guarantee.** Kafka and retries give at-least-once delivery. The device or provider must
  deduplicate by code to show each confirmation once.
- **Redis is not the source of truth.** The database constraint guarantees uniqueness.
- **Backpressure.** Offline guests accumulate. Retries need long intervals, and delivery on device
  reconnection is better than polling.
- **Privacy.** Encrypt guest contact data, require authentication and keep codes out of logs.

## 4. Migration path

1. Replace the file repository with a database implementation behind `BookingRepository`.
2. Add the outbox and move delivery to separate workers consuming from Kafka.
3. Add the cache, the gateway and dashboards, then load test before sizing partitions and replicas.

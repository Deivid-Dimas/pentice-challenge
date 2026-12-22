package com.pentice.booking.infrastructure.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.pentice.booking.application.AcknowledgementService;
import com.pentice.booking.application.BookingCreatedEvent;
import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.DeliveryStatus;
import com.pentice.booking.infrastructure.persistence.AsyncFileBookingRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Retry, deduplication and recovery behaviour with real collaborators and short timings. */
class DeliveryWorkerTest {

    @TempDir Path dir;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private ExecutorService executor;
    private AsyncFileBookingRepository repository;
    private SimulatedGuestChannel channel;
    private DeliveryWorker worker;

    /** Builds a fresh system over an empty file. */
    @BeforeEach
    void setUp() {
        executor = Executors.newVirtualThreadPerTaskExecutor();
        start();
    }

    /** Stops retries before the temporary directory is removed. */
    @AfterEach
    void tearDown() {
        worker.shutdown();
        executor.close();
    }

    /** Offline for three attempts, delivered on the fourth. */
    @Test
    void retriesUntilTheGuestComesBackOnline() {
        channel.configure(3, 0);

        Booking done = deliver("R1");

        assertThat(done.deliveryAttempts()).isEqualTo(4);
        assertThat(channel.state().inbox()).hasSize(1);
        assertThat(meters.counter("deliveries.retries").count()).isEqualTo(3);
    }

    /** Lost ACKs trigger resends without a second visible message. */
    @Test
    void lostAcksCauseResendsButTheGuestSeesOneMessage() {
        channel.configure(0, 2);

        Booking done = deliver("R1");

        assertThat(done.deliveryAttempts()).isEqualTo(3);
        assertThat(channel.state().inbox()).hasSize(1);
        assertThat(channel.state().duplicatesIgnored()).isEqualTo(2);
        assertThat(meters.counter("deliveries.acknowledged").count()).isEqualTo(1);
    }

    /** A booking left pending is delivered by a new process. */
    @Test
    void resumesPendingBookingsAfterRestart() {
        Booking pending = repository.createIfAbsent("R1", "a@example.com", () -> "abc12")
                .join().booking();
        worker.shutdown();
        start(); // same file, new process state

        worker.recover(null);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(find(pending.confirmationCode()).deliveryStatus())
                        .isEqualTo(DeliveryStatus.ACKNOWLEDGED));
    }

    /** Loads the repository from disk and wires new delivery components. */
    private void start() {
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        repository = new AsyncFileBookingRepository(dir.resolve("b.ndjson"), mapper, executor);
        repository.load().join();
        channel = new SimulatedGuestChannel(
                new AcknowledgementService(repository, meters), executor);
        worker = new DeliveryWorker(repository, channel, executor, meters,
                Duration.ofMillis(300), Duration.ofMillis(20), Duration.ofMillis(100));
    }

    /** Creates a booking, triggers delivery and waits for the ACK. */
    private Booking deliver(String reservationId) {
        String code = repository.createIfAbsent(reservationId, "a@example.com", () -> "abc12")
                .join().booking().confirmationCode();
        worker.onBookingCreated(new BookingCreatedEvent(reservationId, "test"));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(find(code).deliveryStatus()).isEqualTo(DeliveryStatus.ACKNOWLEDGED));
        return find(code);
    }

    /** Reads a booking that must exist. */
    private Booking find(String code) {
        return repository.findByCode(code).join().orElseThrow();
    }
}

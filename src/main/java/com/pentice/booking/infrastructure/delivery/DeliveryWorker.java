package com.pentice.booking.infrastructure.delivery;

import com.pentice.booking.application.BookingCreatedEvent;
import com.pentice.booking.application.GuestDeliveryChannel;
import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.BookingRepository;
import com.pentice.booking.domain.DeliveryStatus;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Keeps one retry chain per unacknowledged booking. The timer thread never does I/O. */
@Component
public class DeliveryWorker {

    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);

    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final Set<String> active = ConcurrentHashMap.newKeySet();
    private final BookingRepository repository;
    private final GuestDeliveryChannel channel;
    private final ExecutorService executor;
    private final Duration ackTimeout;
    private final BackoffPolicy backoff;

    /** Creates the worker with its collaborators and timing settings. */
    public DeliveryWorker(BookingRepository repository, GuestDeliveryChannel channel,
                          ExecutorService virtualThreadExecutor,
                          @Value("${booking.delivery.ack-timeout}") Duration ackTimeout,
                          @Value("${booking.delivery.base-delay}") Duration baseDelay,
                          @Value("${booking.delivery.max-delay}") Duration maxDelay) {
        this.repository = repository;
        this.channel = channel;
        this.executor = virtualThreadExecutor;
        this.ackTimeout = ackTimeout;
        this.backoff = new BackoffPolicy(baseDelay, maxDelay);
    }

    /** Starts delivery for a booking that was just created. */
    @EventListener
    public void onBookingCreated(BookingCreatedEvent event) {
        start(event.reservationId());
    }

    /** After a restart, resumes every booking that was never acknowledged. */
    @EventListener
    public void recover(ApplicationReadyEvent event) {
        repository.findUndelivered()
                .thenAccept(pending -> pending.forEach(b -> start(b.reservationId())))
                .exceptionally(e -> {
                    log.error("Delivery recovery failed", e);
                    return null;
                });
    }

    /** Begins a retry chain unless one is already running for this reservation. */
    private void start(String reservationId) {
        if (active.add(reservationId)) {
            executor.execute(() -> attempt(reservationId));
        }
    }

    /** One delivery attempt. It ends the chain on ACK, otherwise it schedules the next one. */
    private void attempt(String reservationId) {
        repository.update(reservationId, Booking::attempted).whenComplete((found, error) -> {
            if (error != null) { // storage trouble: keep the chain alive
                log.error("Attempt could not be recorded for {}", reservationId, error);
                schedule(reservationId, 1);
                return;
            }
            Booking booking = found.orElse(null);
            if (booking == null || booking.deliveryStatus() == DeliveryStatus.ACKNOWLEDGED) {
                active.remove(reservationId);
                return;
            }
            var payload = new GuestDeliveryChannel.Payload(
                    booking.confirmationCode(), reservationId);
            CompletableFuture.completedFuture(payload)
                    .thenCompose(channel::send)
                    .orTimeout(ackTimeout.toMillis(), TimeUnit.MILLISECONDS)
                    .thenCompose(ignored -> repository.update(reservationId, Booking::sent))
                    .whenComplete((ignored, failure) -> {
                        if (failure != null) {
                            log.warn("Attempt {} failed for {}: {}", booking.deliveryAttempts(),
                                    reservationId, failure.getMessage());
                        }
                        schedule(reservationId, booking.deliveryAttempts());
                    });
        });
    }

    /** Waits for the ACK timeout plus backoff, then retries on a virtual thread. */
    private void schedule(String reservationId, int attempts) {
        if (timer.isShutdown()) return;
        long delay = ackTimeout.plus(backoff.delayAfter(attempts)).toMillis();
        timer.schedule(() -> executor.execute(() -> attempt(reservationId)),
                delay, TimeUnit.MILLISECONDS);
    }

    /** Stops pending retries; recovery resumes them on the next start. */
    @PreDestroy
    public void shutdown() {
        timer.shutdownNow();
    }
}

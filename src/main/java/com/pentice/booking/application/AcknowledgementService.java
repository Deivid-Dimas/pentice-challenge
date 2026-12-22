package com.pentice.booking.application;

import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.BookingRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AcknowledgementService {

    private static final Logger log = LoggerFactory.getLogger(AcknowledgementService.class);

    private final BookingRepository repository;
    private final Counter acknowledged;

    /** Creates the service over the booking repository. */
    public AcknowledgementService(BookingRepository repository, MeterRegistry meters) {
        this.repository = repository;
        this.acknowledged = meters.counter("deliveries.acknowledged");
    }

    /** Records the guest's ACK. Safe to repeat; empty when the code is unknown. */
    public CompletableFuture<Optional<Booking>> acknowledge(String code) {
        return repository.findByCode(code).thenCompose(found -> found
                .map(b -> record(b.reservationId()))
                .orElseGet(() -> CompletableFuture.completedFuture(Optional.empty())));
    }

    /** Stores the ACK and counts it only the first time. */
    private CompletableFuture<Optional<Booking>> record(String reservationId) {
        var first = new AtomicBoolean();
        return repository.update(reservationId, current -> {
            Booking next = current.acknowledged(Instant.now());
            first.set(!next.equals(current));
            return next;
        }).thenApply(updated -> {
            if (first.get()) {
                acknowledged.increment();
                updated.ifPresent(b -> LogContext.with(null, reservationId, b.confirmationCode(),
                        () -> log.info("Delivery acknowledged")));
            }
            return updated;
        });
    }
}

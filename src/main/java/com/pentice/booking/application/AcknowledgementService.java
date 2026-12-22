package com.pentice.booking.application;

import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.BookingRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.springframework.stereotype.Service;

@Service
public class AcknowledgementService {

    private final BookingRepository repository;

    /** Creates the service over the booking repository. */
    public AcknowledgementService(BookingRepository repository) {
        this.repository = repository;
    }

    /** Records the guest's ACK. Safe to repeat; empty when the code is unknown. */
    public CompletableFuture<Optional<Booking>> acknowledge(String code) {
        return repository.findByCode(code).thenCompose(found -> found
                .map(b -> repository.update(b.reservationId(),
                        current -> current.acknowledged(Instant.now())))
                .orElseGet(() -> CompletableFuture.completedFuture(Optional.empty())));
    }
}

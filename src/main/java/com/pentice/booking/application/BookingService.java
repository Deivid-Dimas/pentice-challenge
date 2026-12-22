package com.pentice.booking.application;

import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.BookingRepository;
import com.pentice.booking.domain.BookingRepository.CreateResult;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final BookingRepository repository;
    private final ConfirmationCodeGenerator codeGenerator;
    private final ApplicationEventPublisher events;

    private final Counter created;

    /** Creates the service with its collaborators. */
    public BookingService(BookingRepository repository, ConfirmationCodeGenerator codeGenerator,
                          ApplicationEventPublisher events, MeterRegistry meters) {
        this.created = meters.counter("bookings.created");
        this.repository = repository;
        this.codeGenerator = codeGenerator;
        this.events = events;
    }

    /**
     * Creates a booking, or returns the existing one for the same reservationId.
     * Delivery is triggered only for new bookings, and only after they are on disk.
     */
    public CompletableFuture<CreateResult> create(String reservationId, String guest) {
        String correlationId = MDC.get("correlationId"); // read on the request thread
        return repository.createIfAbsent(reservationId, guest, codeGenerator)
                .thenApply(result -> {
                    if (result.created()) {
                        created.increment();
                        Booking booking = result.booking();
                        LogContext.with(correlationId, reservationId, booking.confirmationCode(),
                                () -> log.info("Booking created"));
                        requestDelivery(booking, correlationId);
                    }
                    return result;
                });
    }

    /** Looks up a booking by its confirmation code. */
    public CompletableFuture<Optional<Booking>> findByCode(String code) {
        return repository.findByCode(code);
    }

    /**
     * Announces a new booking. A failure here must not fail the request: the booking is
     * already stored as pending, so startup recovery (phase 3) can pick it up.
     */
    private void requestDelivery(Booking booking, String correlationId) {
        try {
            events.publishEvent(new BookingCreatedEvent(booking.reservationId(), correlationId));
        } catch (RuntimeException e) {
            log.error("Could not request delivery for reservation {}", booking.reservationId(), e);
        }
    }
}

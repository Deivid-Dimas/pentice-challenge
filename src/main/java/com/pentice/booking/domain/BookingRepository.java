package com.pentice.booking.domain;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

public interface BookingRepository {

    record CreateResult(Booking booking, boolean created) {}

    /** Atomic: one booking per reservationId, one reservation per code. */
    CompletableFuture<CreateResult> createIfAbsent(String reservationId, String guest,
                                                   Supplier<String> codeSupplier);

    /** Atomic read-modify-write, so an ACK and a retry cannot overwrite each other. */
    CompletableFuture<Optional<Booking>> update(String reservationId, UnaryOperator<Booking> change);

    /** Finds the booking that owns a confirmation code. */
    CompletableFuture<Optional<Booking>> findByCode(String code);

    /** Every booking not yet acknowledged. */
    CompletableFuture<List<Booking>> findUndelivered();
}

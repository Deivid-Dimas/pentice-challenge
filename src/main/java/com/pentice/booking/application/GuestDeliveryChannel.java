package com.pentice.booking.application;

import java.util.concurrent.CompletableFuture;

/** Outbound port towards the guest's device. */
public interface GuestDeliveryChannel {

    /** The message the guest receives. */
    record Payload(String confirmationCode, String reservationId) {}

    /** Sends the message. Success means "handed over", NOT "received": only an ACK proves that. */
    CompletableFuture<Void> send(Payload payload);
}

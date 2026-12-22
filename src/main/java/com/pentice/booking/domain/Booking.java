package com.pentice.booking.domain;

import java.time.Instant;

public record Booking(String reservationId, String confirmationCode, String guest,
                      DeliveryStatus deliveryStatus, Instant createdAt,
                      Instant acknowledgedAt, int deliveryAttempts) {

    /** Creates a new booking that is waiting to be delivered. */
    public static Booking pending(String reservationId, String code, String guest, Instant now) {
        return new Booking(reservationId, code, guest, DeliveryStatus.PENDING_DELIVERY, now, null, 0);
    }

    /** Counts one delivery attempt. An acknowledged booking never changes again. */
    public Booking attempted() {
        if (deliveryStatus == DeliveryStatus.ACKNOWLEDGED) return this;
        return new Booking(reservationId, confirmationCode, guest, deliveryStatus,
                createdAt, null, deliveryAttempts + 1);
    }

    /** Marks that the channel accepted the message; the ACK is still pending. */
    public Booking sent() {
        if (deliveryStatus == DeliveryStatus.ACKNOWLEDGED) return this;
        return new Booking(reservationId, confirmationCode, guest, DeliveryStatus.SENT,
                createdAt, null, deliveryAttempts);
    }

    /** Idempotent: a duplicate ACK keeps the first timestamp. */
    public Booking acknowledged(Instant when) {
        if (deliveryStatus == DeliveryStatus.ACKNOWLEDGED) return this;
        return new Booking(reservationId, confirmationCode, guest, DeliveryStatus.ACKNOWLEDGED,
                createdAt, when, deliveryAttempts);
    }
}

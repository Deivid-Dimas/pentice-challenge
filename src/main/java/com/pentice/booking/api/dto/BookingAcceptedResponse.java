package com.pentice.booking.api.dto;

import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.DeliveryStatus;
import java.time.Instant;

/** Response of POST /bookings. It deliberately omits the code: that travels out-of-band. */
public record BookingAcceptedResponse(String reservationId, DeliveryStatus deliveryStatus,
                                      Instant createdAt) {

    /** Maps a booking to its public acknowledgement, leaving out the confirmation code. */
    public static BookingAcceptedResponse from(Booking booking) {
        return new BookingAcceptedResponse(booking.reservationId(), booking.deliveryStatus(),
                booking.createdAt());
    }
}

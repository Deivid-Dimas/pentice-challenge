package com.pentice.booking.application;

public class BookingNotFoundException extends RuntimeException {

    /** Builds the error for a confirmation code that matches no booking. */
    public BookingNotFoundException(String code) {
        super("No booking found for confirmation code " + code);
    }
}

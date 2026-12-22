package com.pentice.booking.api.dto;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /bookings. */
public record CreateBookingRequest(@NotBlank String reservationId, @NotBlank String guest) {}

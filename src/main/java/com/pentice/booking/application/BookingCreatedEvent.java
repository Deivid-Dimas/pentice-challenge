package com.pentice.booking.application;

/** Published once per new booking, after it is persisted. Phase 3 delivers from this event. */
public record BookingCreatedEvent(String reservationId, String correlationId) {}

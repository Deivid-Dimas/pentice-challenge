package com.pentice.booking.api;

import com.pentice.booking.api.dto.BookingAcceptedResponse;
import com.pentice.booking.api.dto.CreateBookingRequest;
import com.pentice.booking.application.BookingNotFoundException;
import com.pentice.booking.application.BookingService;
import com.pentice.booking.domain.Booking;
import jakarta.validation.Valid;
import java.util.concurrent.CompletableFuture;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BookingController {

    private final BookingService service;

    /** Creates the controller on top of the booking service. */
    public BookingController(BookingService service) {
        this.service = service;
    }

    /** Accepts a booking: 201 when new, 200 when the reservationId already existed. */
    @PostMapping("/bookings")
    public CompletableFuture<ResponseEntity<BookingAcceptedResponse>> create(
            @Valid @RequestBody CreateBookingRequest request) {
        return service.create(request.reservationId(), request.guest())
                .thenApply(result -> ResponseEntity
                        .status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                        .body(BookingAcceptedResponse.from(result.booking())));
    }

    /** Returns the booking for a 5-character code, or fails with 404. */
    @GetMapping("/{code:[a-zA-Z0-9]{5}}")
    public CompletableFuture<Booking> findByCode(@PathVariable String code) {
        return service.findByCode(code)
                .thenApply(found -> found.orElseThrow(() -> new BookingNotFoundException(code)));
    }
}

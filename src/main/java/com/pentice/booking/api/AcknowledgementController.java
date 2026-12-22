package com.pentice.booking.api;

import com.pentice.booking.application.AcknowledgementService;
import com.pentice.booking.application.BookingNotFoundException;
import java.util.concurrent.CompletableFuture;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AcknowledgementController {

    private final AcknowledgementService service;

    /** Creates the controller over the acknowledgement service. */
    public AcknowledgementController(AcknowledgementService service) {
        this.service = service;
    }

    /** The guest device confirms receipt: 204, or 404 for an unknown code. */
    @PostMapping("/confirmations/{code}/ack")
    public CompletableFuture<ResponseEntity<Void>> acknowledge(@PathVariable String code) {
        return service.acknowledge(code).thenApply(found -> {
            if (found.isEmpty()) throw new BookingNotFoundException(code);
            return ResponseEntity.noContent().build();
        });
    }
}

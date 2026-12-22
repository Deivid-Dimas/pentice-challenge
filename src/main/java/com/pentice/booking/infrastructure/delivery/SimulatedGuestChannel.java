package com.pentice.booking.infrastructure.delivery;

import com.pentice.booking.application.AcknowledgementService;
import com.pentice.booking.application.GuestDeliveryChannel;
import com.pentice.booking.application.LogContext;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Plays both the network and the guest's device. Nothing leaves the process. */
@Component
public class SimulatedGuestChannel implements GuestDeliveryChannel {

    /** Snapshot of the simulator: pending faults, what the device shows and ignored copies. */
    public record State(int offlineAttempts, int lostAcks, List<Payload> inbox,
                        int duplicatesIgnored) {}

    private static final Logger log = LoggerFactory.getLogger(SimulatedGuestChannel.class);

    private final AtomicInteger offlineAttempts = new AtomicInteger();
    private final AtomicInteger lostAcks = new AtomicInteger();
    private final AtomicInteger duplicates = new AtomicInteger();
    private final Set<String> processed = ConcurrentHashMap.newKeySet();
    private final List<Payload> inbox = new CopyOnWriteArrayList<>();
    private final AcknowledgementService acknowledgements;
    private final ExecutorService executor;

    /** Creates the simulator; the device sends its ACKs to the acknowledgement service. */
    public SimulatedGuestChannel(AcknowledgementService acknowledgements,
                                 ExecutorService virtualThreadExecutor) {
        this.acknowledgements = acknowledgements;
        this.executor = virtualThreadExecutor;
    }

    /** Delivers to the device, or fails while the guest is offline. */
    @Override
    public CompletableFuture<Void> send(Payload payload) {
        return CompletableFuture.runAsync(() -> {
            if (consume(offlineAttempts)) {
                throw new IllegalStateException("guest offline");
            }
            receive(payload);
        }, executor);
    }

    /** Sets how many upcoming sends fail and how many upcoming ACKs are lost (0 = healthy). */
    public void configure(int offline, int lost) {
        offlineAttempts.set(offline);
        lostAcks.set(lost);
    }

    /** Current simulator state. */
    public State state() {
        return new State(offlineAttempts.get(), lostAcks.get(), List.copyOf(inbox),
                duplicates.get());
    }

    /** Device side: show each code only once, but ACK every copy so the server can stop. */
    private void receive(Payload payload) {
        if (processed.add(payload.confirmationCode())) {
            inbox.add(payload);
            logFor(payload, "Guest received the confirmation");
        } else {
            duplicates.incrementAndGet();
            logFor(payload, "Guest ignored a duplicate");
        }
        if (consume(lostAcks)) {
            logFor(payload, "ACK lost in the network");
            return;
        }
        acknowledgements.acknowledge(payload.confirmationCode()).exceptionally(e -> {
            log.warn("ACK failed for {}", payload.confirmationCode(), e);
            return null; // the server will resend and the device will ACK again
        });
    }

    /** Logs a device event with the booking identifiers. */
    private static void logFor(Payload payload, String message) {
        LogContext.with(null, payload.reservationId(), payload.confirmationCode(),
                () -> log.info(message));
    }

    /** Uses up one pending fault, if there is any. */
    private static boolean consume(AtomicInteger remaining) {
        return remaining.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0;
    }
}

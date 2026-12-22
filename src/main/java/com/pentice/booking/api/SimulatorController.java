package com.pentice.booking.api;

import com.pentice.booking.infrastructure.delivery.SimulatedGuestChannel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only controls for the simulated guest. */
@RestController
@RequestMapping("/simulator")
public class SimulatorController {

    /** Faults to inject. */
    public record Faults(@PositiveOrZero int offlineAttempts, @PositiveOrZero int lostAcks) {}

    private final SimulatedGuestChannel channel;

    /** Creates the controller over the simulated channel. */
    public SimulatorController(SimulatedGuestChannel channel) {
        this.channel = channel;
    }

    /** Shows pending faults, the guest inbox and the ignored duplicates. */
    @GetMapping
    public SimulatedGuestChannel.State state() {
        return channel.state();
    }

    /** Changes the faults at runtime and returns the new state. */
    @PutMapping
    public SimulatedGuestChannel.State configure(@Valid @RequestBody Faults faults) {
        channel.configure(faults.offlineAttempts(), faults.lostAcks());
        return channel.state();
    }
}

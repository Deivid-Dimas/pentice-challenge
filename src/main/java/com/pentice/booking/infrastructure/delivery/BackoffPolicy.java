package com.pentice.booking.infrastructure.delivery;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/** Exponential backoff with "equal jitter": a random delay between half and all of the step. */
public record BackoffPolicy(Duration base, Duration max) {

    /** Delay to add after the given number of attempts (1 or more). */
    public Duration delayAfter(int attempts) {
        int exponent = Math.min(Math.max(attempts - 1, 0), 20); // bounded to avoid overflow
        long step = Math.min(max.toMillis(), base.toMillis() << exponent);
        long half = step / 2;
        return Duration.ofMillis(half + ThreadLocalRandom.current().nextLong(step - half + 1));
    }
}

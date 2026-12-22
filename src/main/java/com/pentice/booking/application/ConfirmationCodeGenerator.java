package com.pentice.booking.application;

import java.security.SecureRandom;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** Random candidates only; the repository guarantees uniqueness atomically. */
@Component
public class ConfirmationCodeGenerator implements Supplier<String> {

    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int LENGTH = 5;

    private final SecureRandom random = new SecureRandom();

    /** Returns a random 5-character alphanumeric candidate code. */
    @Override
    public String get() {
        var code = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}

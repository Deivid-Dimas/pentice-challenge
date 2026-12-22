package com.pentice.booking.application;

import org.slf4j.MDC;

/** Adds booking identifiers to the logging context, so JSON logs carry them as fields. */
public final class LogContext {

    /** Not instantiable. */
    private LogContext() {}

    /** Runs a log statement with the given identifiers; null values are left out. */
    public static void with(String correlationId, String reservationId, String code,
                            Runnable statement) {
        var previous = MDC.getCopyOfContextMap();
        try {
            put("correlationId", correlationId);
            put("reservationId", reservationId);
            put("confirmationCode", code);
            statement.run();
        } finally {
            if (previous == null) MDC.clear();
            else MDC.setContextMap(previous);
        }
    }

    /** Puts one value into the context when present. */
    private static void put(String key, String value) {
        if (value != null) MDC.put(key, value);
    }
}

package com.pentice.booking.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.pentice.booking.application.ConfirmationCodeGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AsyncFileBookingRepositoryTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    /** Verifies idempotency, unique codes and recovery after a half-written record. */
    @Test
    void concurrentCreatesAreIdempotentUniqueAndSurviveRestart(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("bookings.ndjson");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var repository = new AsyncFileBookingRepository(file, mapper, executor);
            repository.load().join();
            var codes = new ConfirmationCodeGenerator();

            // 200 requests over 50 reservation ids
            var results = IntStream.range(0, 200)
                    .mapToObj(i -> repository.createIfAbsent("R" + i % 50, "a@example.com", codes))
                    .toList().stream().map(CompletableFuture::join).toList();

            assertThat(results).filteredOn(r -> r.created()).hasSize(50);
            assertThat(results).extracting(r -> r.booking().confirmationCode())
                    .allMatch(c -> c.matches("[a-zA-Z0-9]{5}"));
            assertThat(results.stream().map(r -> r.booking().confirmationCode()).distinct())
                    .hasSize(50);

            // simulate a crash in the middle of an append, then restart
            Files.writeString(file, "{\"reservationId\":\"BRO", StandardOpenOption.APPEND);
            var restarted = new AsyncFileBookingRepository(file, mapper, executor);
            restarted.load().join();

            assertThat(restarted.findUndelivered().join()).hasSize(50);
            assertThat(Files.readAllLines(file)).hasSize(50);
        }
    }
}

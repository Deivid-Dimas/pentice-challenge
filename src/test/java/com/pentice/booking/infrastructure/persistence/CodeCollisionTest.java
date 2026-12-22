package com.pentice.booking.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodeCollisionTest {

    /** Random codes rarely collide, so the collision is forced here. */
    @Test
    void drawsAgainWhenTheCodeIsTaken(@TempDir Path dir) {
        var codes = List.of("aaaaa", "aaaaa", "bbbbb").iterator();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var repository = new AsyncFileBookingRepository(dir.resolve("b.ndjson"),
                    new ObjectMapper().registerModule(new JavaTimeModule()), executor);
            repository.load().join();

            repository.createIfAbsent("R1", "a@example.com", codes::next).join();
            var second = repository.createIfAbsent("R2", "b@example.com", codes::next).join();

            assertThat(second.booking().confirmationCode()).isEqualTo("bbbbb");
        }
    }
}

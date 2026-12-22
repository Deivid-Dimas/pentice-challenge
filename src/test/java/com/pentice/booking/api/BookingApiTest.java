package com.pentice.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pentice.booking.infrastructure.delivery.SimulatedGuestChannel;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** End-to-end HTTP behaviour against the full Spring context. */
@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @TempDir static Path dir;

    @Autowired MockMvc mvc;
    @Autowired SimulatedGuestChannel channel;

    /** Points the application at a temporary file. */
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("booking.repository.path", () -> dir.resolve("api.ndjson").toString());
    }

    /** Full flow: create, repeat, deliver, look up and acknowledge. */
    @Test
    void createsOnceDeliversOutOfBandAndResolvesTheCode() throws Exception {
        perform(booking("R100")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.confirmationCode").doesNotExist());
        perform(booking("R100")).andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(10)).until(() -> channel.state().inbox().stream()
                .anyMatch(p -> p.reservationId().equals("R100")));
        var messages = channel.state().inbox().stream()
                .filter(p -> p.reservationId().equals("R100")).toList();
        assertThat(messages).hasSize(1);

        perform(get("/{code}", messages.getFirst().confirmationCode()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservationId").value("R100"));
        perform(post("/confirmations/{code}/ack", messages.getFirst().confirmationCode()))
                .andExpect(status().isNoContent());
    }

    /** A blank reservationId is rejected with 400. */
    @Test
    void rejectsBlankFields() throws Exception {
        mvc.perform(booking("")).andExpect(status().isBadRequest());
    }

    /** Unknown codes give 404 on lookup and on ACK. */
    @Test
    void unknownCodeIsNotFound() throws Exception {
        perform(get("/{code}", "zzzzz")).andExpect(status().isNotFound());
        perform(post("/confirmations/{code}/ack", "zzzzz")).andExpect(status().isNotFound());
    }

    /** The health endpoint answers 200. */
    @Test
    void healthIsExposed() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    /** Builds a booking creation request. */
    private static MockHttpServletRequestBuilder booking(String reservationId) {
        return post("/bookings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"%s\",\"guest\":\"a@example.com\"}"
                        .formatted(reservationId));
    }

    /** Runs a request handled asynchronously and returns the final response. */
    private ResultActions perform(MockHttpServletRequestBuilder builder) throws Exception {
        var started = mvc.perform(builder);
        var result = started.andReturn();
        if (!result.getRequest().isAsyncStarted()) return started;
        started.andExpect(request().asyncStarted());
        return mvc.perform(asyncDispatch(result));
    }
}

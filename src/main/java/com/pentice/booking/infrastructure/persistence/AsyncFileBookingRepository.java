package com.pentice.booking.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.pentice.booking.domain.Booking;
import com.pentice.booking.domain.BookingRepository;
import com.pentice.booking.domain.DeliveryStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * In-memory index backed by an append-only NDJSON log (last line per reservationId wins).
 * Writes are flushed to disk BEFORE they become visible in memory.
 */
public class AsyncFileBookingRepository implements BookingRepository {

    private static final int MAX_CODE_ATTEMPTS = 100;

    private final Map<String, Booking> byReservation = new ConcurrentHashMap<>();
    private final Map<String, String> reservationByCode = new ConcurrentHashMap<>();
    private final ReentrantLock writeLock = new ReentrantLock();
    private final Path file;
    private final ObjectMapper mapper;
    private final Executor executor;

    /** Creates the repository over a log file, a JSON mapper and an I/O executor. */
    public AsyncFileBookingRepository(Path file, ObjectMapper mapper, Executor executor) {
        this.file = file;
        this.mapper = mapper;
        this.executor = executor;
    }

    /** Must complete before the repository is used. */
    public CompletableFuture<Void> load() {
        return CompletableFuture.runAsync(() -> locked(() -> {
            try {
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                if (Files.notExists(file)) return null;
                byte[] bytes = Files.readAllBytes(file);
                // Only newline-terminated records are complete; drop a half-written tail.
                int end = bytes.length;
                while (end > 0 && bytes[end - 1] != '\n') end--;
                if (end < bytes.length) truncate(end);
                for (String line : new String(bytes, 0, end, StandardCharsets.UTF_8).split("\n")) {
                    if (!line.isBlank()) index(mapper.readValue(line, Booking.class));
                }
                return null;
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot load " + file, e);
            }
        }), executor);
    }

    /** Stores a new booking, or returns the existing one for that reservationId. */
    @Override
    public CompletableFuture<CreateResult> createIfAbsent(String reservationId, String guest,
                                                          Supplier<String> codeSupplier) {
        return CompletableFuture.supplyAsync(() -> locked(() -> {
            Booking existing = byReservation.get(reservationId);
            if (existing != null) return new CreateResult(existing, false);
            var booking = Booking.pending(reservationId, freeCode(codeSupplier), guest, Instant.now());
            persist(booking);
            return new CreateResult(booking, true);
        }), executor);
    }

    /** Applies a change to a booking under the write lock and persists it. */
    @Override
    public CompletableFuture<Optional<Booking>> update(String reservationId,
                                                       UnaryOperator<Booking> change) {
        return CompletableFuture.supplyAsync(() -> locked(() -> {
            Booking current = byReservation.get(reservationId);
            if (current == null) return Optional.<Booking>empty();
            Booking next = change.apply(current);
            if (!next.equals(current)) persist(next);
            return Optional.of(next);
        }), executor);
    }

    /** Resolves a confirmation code from the in-memory index. */
    @Override
    public CompletableFuture<Optional<Booking>> findByCode(String code) {
        return CompletableFuture.supplyAsync(
                () -> Optional.ofNullable(reservationByCode.get(code)).map(byReservation::get),
                executor);
    }

    /** Lists bookings that have not been acknowledged yet. */
    @Override
    public CompletableFuture<List<Booking>> findUndelivered() {
        return CompletableFuture.supplyAsync(() -> byReservation.values().stream()
                .filter(b -> b.deliveryStatus() != DeliveryStatus.ACKNOWLEDGED)
                .toList(), executor);
    }

    /** Draws candidates until one is unused. Caller holds the write lock. */
    private String freeCode(Supplier<String> supplier) {
        for (int i = 0; i < MAX_CODE_ATTEMPTS; i++) {
            String code = supplier.get();
            if (!reservationByCode.containsKey(code)) return code;
        }
        throw new IllegalStateException("No free confirmation code found");
    }

    // Caller holds writeLock.
    /** Appends one record, flushes it and then updates memory. Caller holds the write lock. */
    private void persist(Booking booking) {
        try {
            byte[] json = mapper.writer().without(SerializationFeature.INDENT_OUTPUT)
                    .writeValueAsBytes(booking);
            var buffer = ByteBuffer.allocate(json.length + 1).put(json).put((byte) '\n').flip();
            try (var channel = FileChannel.open(file,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                long start = channel.size();
                try {
                    channel.position(start);
                    while (buffer.hasRemaining()) channel.write(buffer);
                    channel.force(false);
                } catch (IOException e) {
                    channel.truncate(start); // never leave a partial record behind
                    throw e;
                }
            }
            index(booking);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + file, e);
        }
    }

    /** Cuts the log back to the given size. */
    private void truncate(long size) throws IOException {
        try (var channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.truncate(size);
        }
    }

    /** Puts a booking into both in-memory indexes. */
    private void index(Booking booking) {
        byReservation.put(booking.reservationId(), booking);
        reservationByCode.put(booking.confirmationCode(), booking.reservationId());
    }

    /** Runs an action while holding the write lock. */
    private <T> T locked(Supplier<T> action) {
        writeLock.lock();
        try {
            return action.get();
        } finally {
            writeLock.unlock();
        }
    }
}

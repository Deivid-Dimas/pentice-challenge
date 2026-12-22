package com.pentice.booking.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pentice.booking.domain.BookingRepository;
import java.nio.file.Path;
import java.util.concurrent.Executor;

/** Add a new storage by adding a Type and its case; callers only see BookingRepository. */
public final class BookingRepositoryFactory {

    public enum Type { FILE }

    /** Not instantiable. */
    private BookingRepositoryFactory() {}

    /** Builds and loads the repository for the configured storage type. */
    public static BookingRepository create(Type type, Path path, ObjectMapper mapper,
                                           Executor executor) {
        return switch (type) {
            case FILE -> {
                var repository = new AsyncFileBookingRepository(path, mapper, executor);
                repository.load().join(); // fail fast at startup
                yield repository;
            }
        };
    }
}

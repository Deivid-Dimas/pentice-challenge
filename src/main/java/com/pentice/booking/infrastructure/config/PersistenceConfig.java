package com.pentice.booking.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pentice.booking.domain.BookingRepository;
import com.pentice.booking.infrastructure.persistence.BookingRepositoryFactory;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PersistenceConfig {

    /** Executor that runs each I/O task on its own virtual thread. */
    @Bean(destroyMethod = "close")
    ExecutorService virtualThreadExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /** Wires the repository from the booking.repository.* properties. */
    @Bean
    BookingRepository bookingRepository(
            @Value("${booking.repository.type}") BookingRepositoryFactory.Type type,
            @Value("${booking.repository.path}") Path path,
            ObjectMapper mapper, ExecutorService virtualThreadExecutor) {
        return BookingRepositoryFactory.create(type, path, mapper, virtualThreadExecutor);
    }
}

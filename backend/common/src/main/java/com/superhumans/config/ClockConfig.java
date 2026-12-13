package com.superhumans.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The single application clock. Schedule calculations must use it instead of
 * {@code ZonedDateTime.now()} so tests and future jobs share one time source.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
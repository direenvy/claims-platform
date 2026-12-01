package com.claimsplatform;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PlatformConfig {

    /**
     * The one source of time in the application.
     *
     * <p>The domain takes {@code Instant} as a parameter and never calls
     * {@code Instant.now()}, so the clock has to come from somewhere. Making it a bean
     * means a test can substitute a fixed clock without touching production code, and
     * there is exactly one place that decides what "now" means.
     *
     * <p>UTC, deliberately. Claims arrive from six markets in different time zones;
     * storing anything other than UTC and converting at the edges is how you end up
     * with an SLA that behaves differently in Auckland than in Kuala Lumpur.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}

package com.claimsplatform.claims.messaging;

import com.claimsplatform.shared.events.ClaimEventMessage;
import com.claimsplatform.shared.events.ClaimTopics;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Hands one claim event to Kafka, synchronously.
 *
 * <p><b>Why synchronous.</b> The drainer must not mark an event published until the
 * broker has actually accepted it. Firing and forgetting would let a dropped message
 * be recorded as delivered, and because the outbox row is then no longer null the
 * event would never be retried — a silent permanent loss, which is the one failure
 * mode an outbox exists to prevent. Waiting makes the drainer slower and correct.
 *
 * <p><b>Why the payload is serialised here rather than by a JSON serializer.</b> Spring
 * Kafka's {@code JsonSerializer} writes the producer's fully-qualified class name into a
 * message header and the default deserializer reads it back, which quietly couples the
 * consumer to the producer's package layout. Serialising to a string myself means the
 * wire format is exactly the record in {@code shared.events} and nothing else, and a
 * consumer in another language could read it. The {@code ObjectMapper} injected here is
 * the application's own, so events and HTTP responses cannot drift apart in how they
 * render an {@code Instant} or a {@code BigDecimal}.
 */
@Component
public class ClaimEventPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final long sendTimeoutMs;

    public ClaimEventPublisher(KafkaTemplate<String, String> kafka,
                               ObjectMapper json,
                               @Value("${claims.outbox.send-timeout-ms:5000}") long sendTimeoutMs) {
        this.kafka = kafka;
        this.json = json;
        this.sendTimeoutMs = sendTimeoutMs;
    }

    /**
     * Publishes the message, or throws.
     *
     * <p>Keyed by claim id, so a claim's events land in one partition and arrive in the
     * order they happened. Everything downstream depends on that, including the
     * projection's sequence guard being able to treat a lower sequence number as a
     * duplicate rather than as a reordering it has to buffer.
     */
    public void publish(ClaimEventMessage message) {
        String payload = json.writeValueAsString(message);
        try {
            kafka.send(ClaimTopics.CLAIM_EVENTS, message.partitionKey(), payload)
                    .get(sendTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // Restore the flag rather than swallow it: this thread is a scheduled task
            // and something is trying to shut it down.
            Thread.currentThread().interrupt();
            throw new EventPublicationException(message, e);
        } catch (ExecutionException | TimeoutException e) {
            throw new EventPublicationException(message, e);
        }
    }
}

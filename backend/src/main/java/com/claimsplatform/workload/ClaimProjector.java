package com.claimsplatform.workload;

import com.claimsplatform.shared.events.ClaimEventMessage;
import com.claimsplatform.shared.events.ClaimTopics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Builds the read model from the claim event topic.
 *
 * <p>This is the consumer the outbox publishes to, and the only writer to
 * {@code claim_summary}. It never calls back into the write side: everything it needs
 * arrives in the message, which is what makes this class movable into a separate service
 * without touching anything in {@code claims}.
 *
 * <p><b>Idempotent by construction.</b> The outbox delivers at-least-once, so this will
 * see duplicates, and a projection that adds to a running total would drift every time
 * it did. Nothing here accumulates: each event sets fields to values the message carries,
 * and the sequence guard on {@link ClaimSummary} drops anything already applied. Applying
 * the same message twice therefore produces the same row, which is the property that lets
 * the publisher stay simple.
 */
@Component
public class ClaimProjector {

    private static final Logger log = LoggerFactory.getLogger(ClaimProjector.class);

    private final ClaimSummaryRepository summaries;
    private final ObjectMapper json;

    public ClaimProjector(ClaimSummaryRepository summaries, ObjectMapper json) {
        this.summaries = summaries;
        this.json = json;
    }

    @KafkaListener(
            topics = ClaimTopics.CLAIM_EVENTS,
            groupId = "${claims.projector.group-id:claims-projector}")
    public void onClaimEvent(String payload) {
        ClaimEventMessage message;
        try {
            message = json.readValue(payload, ClaimEventMessage.class);
        } catch (JacksonException e) {
            // A message this consumer cannot parse will never become parseable, so
            // throwing would stall the partition behind it forever - the classic poison
            // pill. Log it and move on; the event is still in the outbox table and in
            // the topic, so nothing is actually lost and the row can be rebuilt by
            // replaying once the bug is fixed.
            //
            // The production answer is a dead-letter topic, which is on the cut list in
            // the architecture plan rather than half-built here.
            log.error("unparseable claim event, skipping: {}", e.getMessage());
            return;
        }

        if (message.schemaVersion() > ClaimEventMessage.CURRENT_SCHEMA_VERSION) {
            // A newer producer is publishing a shape this build does not understand.
            // Skipping is deliberate: guessing at an unknown schema is how a read model
            // ends up confidently wrong, and this is a projection, so the right recovery
            // is to deploy a consumer that understands it and replay.
            log.error("claim event {} has schema version {}, this build understands {} - skipping",
                    message.eventId(), message.schemaVersion(),
                    ClaimEventMessage.CURRENT_SCHEMA_VERSION);
            return;
        }

        project(message);
    }

    /**
     * Applies one message to the read model.
     *
     * <p>Separate from the listener so it can be tested without a broker: everything
     * interesting about this class is in here and in {@link ClaimSummary}, and none of it
     * needs Kafka to be running to be proved correct.
     */
    @Transactional
    public void project(ClaimEventMessage message) {
        ClaimSummary summary = summaries.findById(message.claimId())
                .orElseGet(() -> ClaimSummary.startFrom(message));

        if (!summary.accepts(message)) {
            log.debug("already applied sequence {} for claim {}, ignoring",
                    message.sequenceNo(), message.claimId());
            return;
        }

        summary.apply(message);
        summaries.save(summary);
    }
}

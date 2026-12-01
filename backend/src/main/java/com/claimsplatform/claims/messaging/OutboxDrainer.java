package com.claimsplatform.claims.messaging;

import com.claimsplatform.claims.domain.ClaimEvent;
import com.claimsplatform.claims.persistence.ClaimContextRow;
import com.claimsplatform.claims.persistence.ClaimEventRepository;
import com.claimsplatform.claims.persistence.ClaimRepository;
import com.claimsplatform.shared.events.ClaimEventMessage;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves claim events from the outbox to Kafka.
 *
 * <p>The write side never talks to the broker. A command handler that published inline
 * would have to choose between committing its transaction before the send, and losing
 * the event if the send fails, or after it, and publishing an event for a transaction
 * that then rolls back. Both are wrong, and both are the dual-write problem. The
 * aggregate therefore writes only to its own database, and this class, running on a
 * timer outside any user's request, is the only thing that publishes.
 *
 * <p><b>Delivery is at-least-once, by design.</b> The send and the publication-time
 * update cannot be made atomic: if the broker accepts a message and this instance dies
 * before committing, the next poll republishes it. Chasing exactly-once here would mean
 * transactions spanning Postgres and Kafka, which is a great deal of machinery to avoid
 * writing an idempotent consumer. The consumer is idempotent instead, which is cheaper
 * and still correct when a message is redelivered for reasons that have nothing to do
 * with this class.
 *
 * <p><b>The known cost.</b> A database transaction is held open across network I/O to
 * the broker, because the row locks taken by the select are what stop two instances
 * publishing the same event. A slow broker therefore holds locks and a connection. It
 * is bounded by the batch size and the send timeout rather than left unbounded, and the
 * alternative, claiming rows in one transaction and publishing in another, trades it for
 * a window where a crash leaves rows claimed by nobody. At this size I would rather hold
 * the lock. At a size where that hurts, the answer is a dedicated connection pool for
 * the drainer, not a cleverer protocol.
 */
@Component
public class OutboxDrainer {

    private static final Logger log = LoggerFactory.getLogger(OutboxDrainer.class);

    private final ClaimEventRepository events;
    private final ClaimRepository claims;
    private final ClaimEventPublisher publisher;
    private final Clock clock;
    private final int batchSize;

    public OutboxDrainer(ClaimEventRepository events,
                         ClaimRepository claims,
                         ClaimEventPublisher publisher,
                         Clock clock,
                         @Value("${claims.outbox.batch-size:100}") int batchSize) {
        this.events = events;
        this.claims = claims;
        this.publisher = publisher;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    /**
     * Publishes one batch and returns how many events were published.
     *
     * <p>Called by {@link OutboxSchedule} rather than scheduled here, and the separation
     * is not cosmetic: when this class scheduled itself, the scheduled method called this
     * one directly, which bypasses the Spring proxy and silently discards the
     * {@code @Transactional} below. See the journal entry on that bug. Keeping the timer
     * in another bean means the call arrives through the proxy, where the annotation
     * actually does something.
     *
     * <p>Also makes a test able to drive exactly one batch instead of waiting on a clock.
     */
    @Transactional
    public int drain() {
        List<UUID> claimed = events.lockUnpublishedBatch(batchSize);
        if (claimed.isEmpty()) {
            return 0;
        }

        List<ClaimEvent> batch = events.findAllByIdInOrdered(claimed);
        Map<UUID, ClaimContextRow> context = contextFor(batch);

        List<UUID> published = new ArrayList<>(batch.size());
        for (ClaimEvent event : batch) {
            ClaimContextRow claim = context.get(event.claimId());
            if (claim == null) {
                // Should be unreachable: the event table has an on-delete-cascade
                // foreign key, so an event cannot outlive its claim. If it happens
                // anyway it is a bug, so stop the batch and let the backlog grow
                // visibly rather than skip the event and quietly lose it.
                log.error("event {} has no claim {} - stopping this batch",
                        event.id(), event.claimId());
                break;
            }
            try {
                publisher.publish(messageFor(event, claim));
                published.add(event.id());
            } catch (EventPublicationException e) {
                // Stop the batch rather than continue past it. Continuing could publish
                // a later event for this claim before the one that failed, and the
                // projection's sequence guard would then treat the earlier event as
                // stale and discard it for good. Order is worth more than throughput.
                log.warn("stopping drain at event {}: {}", event.id(), e.getMessage());
                break;
            }
        }

        if (!published.isEmpty()) {
            events.markPublished(published, clock.instant());
            log.debug("published {} of {} claimed events", published.size(), batch.size());
        }
        return published.size();
    }

    private Map<UUID, ClaimContextRow> contextFor(List<ClaimEvent> batch) {
        Set<UUID> claimIds = new HashSet<>();
        for (ClaimEvent event : batch) {
            claimIds.add(event.claimId());
        }
        return claims.findContextByIds(claimIds).stream()
                .collect(Collectors.toMap(ClaimContextRow::claimId, Function.identity()));
    }

    private ClaimEventMessage messageFor(ClaimEvent event, ClaimContextRow claim) {
        return new ClaimEventMessage(
                ClaimEventMessage.CURRENT_SCHEMA_VERSION,
                event.id(),
                event.claimId(),
                event.sequenceNo(),
                event.type().name(),
                event.fromStatus() == null ? null : event.fromStatus().name(),
                event.toStatus().name(),
                event.actorId(),
                event.actorType().name(),
                event.occurredAt(),
                event.amount(),
                event.toStatus().isOpen(),
                claim.reference().value(),
                claim.market().name(),
                claim.market().currencyCode(),
                claim.productLine().name(),
                claim.reportedAt());
    }
}

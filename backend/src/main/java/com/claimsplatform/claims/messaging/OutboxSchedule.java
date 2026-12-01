package com.claimsplatform.claims.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the outbox drainer on a timer.
 *
 * <p><b>Why this is a separate bean.</b> The timer used to live on {@link OutboxDrainer}
 * itself, with the scheduled method calling the transactional one next to it. That is a
 * self-invocation: it does not pass through the Spring proxy, so the
 * {@code @Transactional} on the drain was never applied. The publishing half worked
 * anyway, the bulk update that marks events published failed every second with "no active
 * transaction", and because the failure was caught and logged the symptom was invisible
 * from outside - the read model was correct, so every endpoint looked right, while the
 * same events were republished on every poll. Crossing a bean boundary is what makes the
 * annotation take effect.
 *
 * <p>Which leaves this class with one job, and that is the whole of it.
 */
@Component
public class OutboxSchedule {

    private static final Logger log = LoggerFactory.getLogger(OutboxSchedule.class);

    private final OutboxDrainer drainer;

    public OutboxSchedule(OutboxDrainer drainer) {
        this.drainer = drainer;
    }

    /**
     * Fixed delay rather than fixed rate, so a slow or failing drain does not queue
     * overlapping runs against a broker that is already struggling.
     *
     * <p>The exception is swallowed deliberately. Spring's default handler would log it
     * and keep the schedule, so the catch is not what keeps the task alive - it is here to
     * log one line at the level this failure deserves rather than a stack trace per
     * second, and to make the retry-on-next-poll behaviour explicit at the call site
     * instead of inherited from a framework default.
     */
    @Scheduled(fixedDelayString = "${claims.outbox.poll-interval-ms:1000}")
    public void pollOnce() {
        try {
            drainer.drain();
        } catch (RuntimeException e) {
            log.error("outbox drain failed, will retry on the next poll: {}", e.getMessage());
        }
    }
}

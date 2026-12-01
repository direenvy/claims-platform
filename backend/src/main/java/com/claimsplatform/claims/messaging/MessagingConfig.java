package com.claimsplatform.claims.messaging;

import com.claimsplatform.shared.events.ClaimTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Messaging setup: the topic, and the scheduler the outbox drainer runs on.
 *
 * <p>Scheduling is enabled here rather than on the application class because the drainer
 * is the only thing in the system that needs it. If that stops being true the annotation
 * moves up; until then, enabling it next to its only user keeps the reason findable.
 */
@Configuration
@EnableScheduling
public class MessagingConfig {

    /**
     * Declares the topic rather than relying on broker-side auto-creation.
     *
     * <p>An auto-created topic takes the broker's defaults, which means the partition
     * count, the thing that caps consumer parallelism and cannot be reduced afterwards,
     * ends up decided by whichever broker the application happened to start against.
     * Declaring it makes that a reviewable decision in the repository instead.
     *
     * <p>Three partitions, one replica. Three so that three projector instances could
     * share the work while each claim's events stay in one partition; one replica
     * because this is a single-broker local setup and asking for more would simply fail
     * to start.
     */
    @Bean
    public NewTopic claimEventsTopic() {
        return TopicBuilder.name(ClaimTopics.CLAIM_EVENTS)
                .partitions(3)
                .replicas(1)
                .build();
    }
}

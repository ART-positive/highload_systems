package ru.itmo.courses.events.adapter;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@EnableScheduling
public class MessagingConfiguration {
    @Bean
    @ConditionalOnProperty(name = "app.messaging.enabled", havingValue = "true")
    org.springframework.kafka.core.KafkaAdmin.NewTopics topics() {
        return new org.springframework.kafka.core.KafkaAdmin.NewTopics(
                topic("user-events"),
                topic("course-events"),
                topic("file-events"),
                topic("events.DLT"));
    }

    private NewTopic topic(String name) {
        return TopicBuilder.name(name)
                .partitions(3)
                .replicas(3)
                .config("min.insync.replicas", "2")
                .build();
    }

    @Bean
    CommonErrorHandler kafkaErrors(KafkaTemplate<String, String> kafka) {
        var recoverer =
                new DeadLetterPublishingRecoverer(
                        kafka,
                        (record, ex) -> new TopicPartition("events.DLT", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2));
    }
}

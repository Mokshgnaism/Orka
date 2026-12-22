package com.Orka.config;

import com.Orka.events.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.stream.Stream;

@Configuration
public class KafkaConfig {
    /** In several parts, so that several runs can be worked on at the same time. Events about one thing stay in order. */
    @Bean
    public KafkaAdmin.NewTopics topics() {
        return new KafkaAdmin.NewTopics(Stream.of(KafkaTopics.WORKFLOW_CREATED, KafkaTopics.STATE_ACTIVATED, KafkaTopics.SCRIPT_COMPLETED,
                        KafkaTopics.TASK_INPUT_PROVIDED, KafkaTopics.WORKFLOW_FINISHED, KafkaTopics.WORKFLOW_DEFINITION_CREATED)
                .map(topic -> TopicBuilder.name(topic).partitions(4).replicas(1).build())
                .toArray(NewTopic[]::new));
    }
}

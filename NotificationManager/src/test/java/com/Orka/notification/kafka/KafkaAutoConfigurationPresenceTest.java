package com.Orka.notification.kafka;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The @KafkaListener methods need the default 'kafkaListenerContainerFactory'. In Spring Boot 4 that
 * comes from spring-boot-kafka (spring-boot-starter-kafka); bare spring-kafka leaves it out and the
 * service fails to start.
 */
class KafkaAutoConfigurationPresenceTest {

    @Test
    void bootKafkaAutoConfigurationProvidesTheDefaultListenerContainerFactory() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class))
                .run(context -> assertThat(context).hasBean("kafkaListenerContainerFactory"));
    }
}

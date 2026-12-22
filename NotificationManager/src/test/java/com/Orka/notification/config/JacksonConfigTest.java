package com.Orka.notification.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring Boot 4 auto-configures Jackson 3 (tools.jackson) only. NotificationManager injects the
 * Jackson 2 ObjectMapper, so without its own bean the application fails to start.
 */
class JacksonConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
            .withUserConfiguration(JacksonConfig.class);

    @Test
    void providesAJackson2ObjectMapperThatCanWriteEnvelopes() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ObjectMapper.class);
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            String json = mapper.writeValueAsString(mapper.createObjectNode().put("type", "TEST"));
            assertThat(json).contains("\"type\":\"TEST\"");
        });
    }

    @Test
    void writesARealEnvelopeWithItsInstantAsAnIsoString() {
        runner.run(context -> {
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            com.Orka.notification.model.NotificationEnvelope envelope = new com.Orka.notification.model.NotificationEnvelope(
                    "n1", "STATE_ACTIVATED", "TASK_RUN", "r1", "system", "t", "m",
                    com.Orka.notification.model.NotificationSeverity.values()[0],
                    java.time.Instant.parse("2026-12-21T10:15:30Z"), 2, mapper.createObjectNode());

            String json = mapper.writeValueAsString(envelope);

            assertThat(json).contains("\"createdAt\":\"2026-12-21T10:15:30Z\"");
        });
    }
}

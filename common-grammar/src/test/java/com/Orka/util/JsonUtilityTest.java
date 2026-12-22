package com.Orka.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JsonUtilityTest {

    @Test
    void readsNestedValues() throws Exception {
        JsonNode root = new ObjectMapper().readTree("{\"a\":{\"b\":1}}");
        assertThat(JsonUtility.getValue(root, "$.a.b").asInt()).isEqualTo(1);
    }

    /** Conditions are evaluated before the data exists; that means "not satisfied yet", not a crash. */
    @Test
    void aNestedPathThatIsNotThereYetIsNull() throws Exception {
        assertThat(JsonUtility.getValue(new ObjectMapper().readTree("{}"), "$.a.b.c")).isNull();
    }

    @org.junit.jupiter.api.Test
    void aPathWithoutNamesIsRefused() {
        for (String path : new String[]{"$.", "$..", "$..a", "$.a.", "$.a..b", "$. ", "", "a"}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> JsonUtility.setValue(null, path, com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.numberNode(1)))
                    .as(path).isInstanceOf(IllegalArgumentException.class);
        }
    }
}

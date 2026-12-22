package com.Orka.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

import java.util.Set;
import java.util.stream.Collectors;

/** Checks task input against a state's input_definition.json_schema. */
final class InputSchemaValidator {

    private static final JsonSchemaFactory FACTORY = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    private InputSchemaValidator() {
    }

    /**
     * @return null when the input is valid or the state declares no schema; otherwise a readable list of violations.
     * @throws IllegalStateException when the stored schema itself cannot be parsed (a definition bug, not a client error)
     */
    static String violations(String jsonSchema, JsonNode input) {
        if (jsonSchema == null || jsonSchema.isBlank()) {
            return null;
        }
        JsonSchema schema;
        try {
            schema = FACTORY.getSchema(jsonSchema);
        } catch (RuntimeException e) {
            throw new IllegalStateException("stored input schema is not valid JSON Schema", e);
        }
        Set<ValidationMessage> messages = schema.validate(input);
        if (messages.isEmpty()) {
            return null;
        }
        return messages.stream().map(ValidationMessage::getMessage).sorted().collect(Collectors.joining("; "));
    }
}

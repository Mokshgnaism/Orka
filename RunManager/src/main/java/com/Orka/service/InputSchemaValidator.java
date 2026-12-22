package com.Orka.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

import java.util.Iterator;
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

    /** True when the input has a value for every field the schema lists, required or not. */
    static boolean hasEveryField(String jsonSchema, JsonNode input) {
        if (jsonSchema == null || jsonSchema.isBlank()) {
            return false;
        }
        JsonNode properties;
        try {
            properties = new ObjectMapper().readTree(jsonSchema).get("properties");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored input schema is not valid JSON", e);
        }
        if (properties == null || properties.isEmpty()) {
            return false;
        }
        for (Iterator<String> names = properties.fieldNames(); names.hasNext(); ) {
            if (!input.hasNonNull(names.next())) {
                return false;
            }
        }
        return true;
    }
}

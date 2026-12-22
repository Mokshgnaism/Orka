package com.Orka.util;

import com.Orka.ENUM.typeEnums.ComparisonOperator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.protobuf.Value;
import com.google.protobuf.util.JsonFormat;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.util.PGobject;

import java.sql.SQLException;

//import logging
@Slf4j
public class JsonUtility {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    public static JsonNode getValue(JsonNode root, String jsonPath){
        if(root == null || jsonPath == null){
            return null;
        }

        if(!jsonPath.startsWith("$.")) {
            throw new IllegalArgumentException(jsonPath + " is not a valid json path(doesnt start with '.')");
        }
        String[] parts = jsonPath.substring(2).split("\\.");
        JsonNode current = root;
        for(String part : parts){

            if(current == null){
                return null; // the value is not there (yet)
            }
            current = current.get(part);

        }
        return current;
    }


    public static JsonNode setValue(
            JsonNode original,
            String jsonPath,
            JsonNode value) {
        if(original == null )
            original = JsonNodeFactory.instance.objectNode();
        if (!(original instanceof ObjectNode root)) {
            throw new IllegalArgumentException(
                    "Root must be an ObjectNode");
        }

        if (jsonPath.equals("$")) {
            // The whole document: its fields are set together, anything else stays.
            if (!(value instanceof ObjectNode fields)) {
                throw new IllegalArgumentException("The value for '$' must be an object");
            }
            root.setAll(fields);
            return root;
        }

        if (!jsonPath.startsWith("$."))
            throw new IllegalArgumentException(
                    "Invalid json path");

        String[] parts =
                jsonPath.substring(2).split("\\.");

        if (parts.length == 0 || java.util.Arrays.stream(parts).anyMatch(String::isBlank) || jsonPath.endsWith(".")) {
            throw new IllegalArgumentException("a path names the fields one after the other, as in $.address.city");
        }
        ObjectNode current = root;

        for (int i = 0; i < parts.length - 1; i++) {

            JsonNode child = current.get(parts[i]);

            if (child == null || !child.isObject()) {

                ObjectNode newChild =
                        JsonNodeFactory.instance.objectNode();

                current.set(parts[i], newChild);

                current = newChild;

            } else {

                current = (ObjectNode) child;

            }
        }

        current.set(parts[parts.length - 1], value);

        return root;
    }


    private static java.math.BigDecimal number(JsonNode value) {
        if (value == null || !value.isNumber() && !value.isTextual()) {
            return null;
        }
        try {
            return new java.math.BigDecimal(value.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean compare(
            JsonNode actual,
            JsonNode expected,
            ComparisonOperator operator) {

        if (actual == null)
            return false;

        switch (operator) {

            case EQUAL:

                if (actual.isNumber() && expected.isNumber()) {
                    return Double.compare(
                            actual.asDouble(),
                            expected.asDouble()
                    ) == 0;
                }

                return actual.equals(expected);

            case NOT_EQUAL:
                return !compare(actual, expected, ComparisonOperator.EQUAL);

            case GREATER_THAN: case GREATER_THAN_EQUAL: case LESS_THAN: case LESS_THAN_EQUAL:
                java.math.BigDecimal left = number(actual), right = number(expected);
                // Text that is no number has no size; reading it as 0 would make "abc" less than 5.
                if (left == null || right == null) {
                    return false;
                }
                int order = left.compareTo(right);
                return switch (operator) {
                    case GREATER_THAN -> order > 0;
                    case GREATER_THAN_EQUAL -> order >= 0;
                    case LESS_THAN -> order < 0;
                    default -> order <= 0;
                };

            case EXISTS:
                return !actual.isMissingNode() && !actual.isNull();

            default:
                throw new IllegalArgumentException(
                        "Unsupported operator"
                );
        }
    }
        public static JsonNode translateFromProtobufValue(Value value) {
            try {
                String json = JsonFormat.printer().print(value);
                return OBJECT_MAPPER.readTree(json);
            } catch (Exception e) {
                throw new RuntimeException("Failed to translate protobuf Value to JsonNode", e);
            }
        }

    public static Value translateToProtobufValue(JsonNode value) {
        try {
            Value.Builder builder = Value.newBuilder();

            JsonFormat.parser().merge(
                    OBJECT_MAPPER.writeValueAsString(value),
                    builder
            );

            return builder.build();
        } catch (Exception e) {
            throw new RuntimeException("Failed to translate JsonNode to protobuf Value", e);
        }
    }
    public static PGobject toJson(JsonNode node) throws SQLException {

        PGobject object = new PGobject();
        object.setType("jsonb");
        object.setValue(node.toString());

        return object;
    }
}

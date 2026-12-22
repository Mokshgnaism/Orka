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
        System.out.println("===== JSON ROOT =====");
        System.out.println(root);
        System.out.println(root == null ? "null" : root.getClass());
        System.out.println("=====================");

        if(!jsonPath.startsWith("$.")) {
            throw new IllegalArgumentException(jsonPath + " is not a valid json path(doesnt start with '.')");
        }
        String[] parts = jsonPath.substring(2).split("\\.");
        JsonNode current = root;
        for(String part : parts){
            System.out.println("Current = " + current);
            System.out.println("Looking for = " + part);

            if(current == null){
                return null; // the value is not there (yet)
            }
            current = current.get(part);

            System.out.println("Next = " + current);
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
        log.info("json Path being sent by frontend {}",jsonPath);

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

            case GREATER_THAN:
                return actual.asDouble() >
                        expected.asDouble();

            case GREATER_THAN_EQUAL:
                return actual.asDouble() >=
                        expected.asDouble();

            case LESS_THAN:
                return actual.asDouble() <
                        expected.asDouble();

            case LESS_THAN_EQUAL:
                return actual.asDouble() <=
                        expected.asDouble();

            case EXISTS:
                return !actual.isMissingNode();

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

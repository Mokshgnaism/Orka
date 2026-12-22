package com.Orka.authorization;

import java.util.Objects;
import java.util.UUID;

public record ResourceRef(ResourceType type, UUID id) {

    public ResourceRef {
        Objects.requireNonNull(type, "type");
    }

    public static ResourceRef workflowDefinition(UUID id) {
        return new ResourceRef(ResourceType.WORKFLOW_DEFINITION, id);
    }

    public static ResourceRef taskDefinition(UUID id) {
        return new ResourceRef(ResourceType.TASK_DEFINITION, id);
    }

    public static ResourceRef workflowRun(UUID id) {
        return new ResourceRef(ResourceType.WORKFLOW_RUN, id);
    }

    public static ResourceRef taskRun(UUID id) {
        return new ResourceRef(ResourceType.TASK_RUN, id);
    }
}

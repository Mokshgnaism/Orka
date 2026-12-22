package com.Orka.authorization;

import com.Orka.ENUM.AuthEnums.TASK_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.TASK_RUN_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_DEFINITION_AUTH_ROLE;
import com.Orka.ENUM.AuthEnums.WORKFLOW_RUN_AUTH_ROLE;

import java.util.Optional;

public enum Role {
    WD_MANAGER, WD_CONFIGURATOR, WD_VIEWER,
    TD_MANAGER, TD_CONFIGURATOR, TD_VIEWER, TD_CANDIDATE_ASSIGNEE,
    WR_MANAGER, WR_CONFIGURATOR,
    TR_ASSIGNEE, TR_VIEWER;

    public static Optional<Role> of(WORKFLOW_DEFINITION_AUTH_ROLE role) {
        return Optional.ofNullable(role).map(r -> switch (r) {
            case MANAGER -> WD_MANAGER;
            case CONFIGURATOR -> WD_CONFIGURATOR;
            case VIEWER -> WD_VIEWER;
        });
    }

    public static Optional<Role> of(TASK_DEFINITION_AUTH_ROLE role) {
        return Optional.ofNullable(role).map(r -> switch (r) {
            case MANAGER -> TD_MANAGER;
            case CONFIGURATOR -> TD_CONFIGURATOR;
            case VIEWER -> TD_VIEWER;
            case CANDIDATE_ASSIGNEE -> TD_CANDIDATE_ASSIGNEE;
        });
    }

    public static Optional<Role> of(WORKFLOW_RUN_AUTH_ROLE role) {
        return Optional.ofNullable(role).map(r -> switch (r) {
            case MANAGER -> WR_MANAGER;
            case CONFIGURATOR -> WR_CONFIGURATOR;
        });
    }

    public static Optional<Role> of(TASK_RUN_AUTH_ROLE role) {
        return Optional.ofNullable(role).map(r -> switch (r) {
            case ASSIGNEE -> TR_ASSIGNEE;
            case VIEWER -> TR_VIEWER;
        });
    }
}

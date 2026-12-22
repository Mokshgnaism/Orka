package com.Orka.authorization;

/** Where a held role sits relative to the resource being checked. */
public enum Relation {
    SELF,
    DEFINITION,
    RUN,
    TASK_DEFINITION_OF_RUN,
    CHILD_TASK_DEFINITION
}

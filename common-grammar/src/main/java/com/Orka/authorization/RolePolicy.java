package com.Orka.authorization;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.Orka.authorization.Action.*;
import static com.Orka.authorization.Relation.*;
import static com.Orka.authorization.Role.*;

/**
 * The single source of truth for what each role allows. Anything not in the table is denied.
 * See docs/superpowers/specs/2026-12-21-authorization-model-design.md §5.
 */
public final class RolePolicy {

    private static final Set<Role> ANY_TD = EnumSet.of(TD_MANAGER, TD_CONFIGURATOR, TD_VIEWER, TD_CANDIDATE_ASSIGNEE);
    private static final Set<Role> ANY_WD = EnumSet.of(WD_MANAGER, WD_CONFIGURATOR, WD_VIEWER);

    private static final Map<ResourceType, Map<Relation, Map<Role, Set<Action>>>> TABLE = Map.of(
            ResourceType.WORKFLOW_DEFINITION, Map.of(
                    SELF, Map.of(
                            WD_MANAGER, EnumSet.of(VIEW, START_RUN, MANAGE_ACCESS),
                            WD_CONFIGURATOR, EnumSet.of(VIEW, START_RUN),
                            WD_VIEWER, EnumSet.of(VIEW)),
                    CHILD_TASK_DEFINITION, viewFor(ANY_TD)),
            ResourceType.TASK_DEFINITION, Map.of(
                    SELF, viewFor(ANY_TD),
                    DEFINITION, viewFor(ANY_WD)),
            ResourceType.WORKFLOW_RUN, Map.of(
                    SELF, Map.of(
                            WR_MANAGER, EnumSet.of(VIEW, MANAGE_ACCESS),
                            WR_CONFIGURATOR, EnumSet.of(VIEW)),
                    DEFINITION, Map.of(WD_MANAGER, EnumSet.of(VIEW))),
            ResourceType.TASK_RUN, Map.of(
                    SELF, Map.of(
                            TR_ASSIGNEE, EnumSet.of(VIEW, PROVIDE_INPUT),
                            TR_VIEWER, EnumSet.of(VIEW)),
                    RUN, Map.of(
                            WR_MANAGER, EnumSet.of(VIEW, PROVIDE_INPUT),
                            WR_CONFIGURATOR, EnumSet.of(VIEW)),
                    TASK_DEFINITION_OF_RUN, Map.of(TD_CANDIDATE_ASSIGNEE, EnumSet.of(VIEW, PROVIDE_INPUT)),
                    DEFINITION, Map.of(WD_MANAGER, EnumSet.of(VIEW)))
    );

    private RolePolicy() {
    }

    public static Set<Action> actions(ResourceType target, Collection<HeldRole> held) {
        Map<Relation, Map<Role, Set<Action>>> byRelation = TABLE.getOrDefault(target, Map.of());
        Set<Action> allowed = EnumSet.noneOf(Action.class);
        for (HeldRole heldRole : held) {
            allowed.addAll(byRelation.getOrDefault(heldRole.relation(), Map.of())
                    .getOrDefault(heldRole.role(), Set.of()));
        }
        return allowed;
    }

    private static Map<Role, Set<Action>> viewFor(Set<Role> roles) {
        Map<Role, Set<Action>> map = new java.util.EnumMap<>(Role.class);
        roles.forEach(role -> map.put(role, EnumSet.of(VIEW)));
        return Map.copyOf(map);
    }
}

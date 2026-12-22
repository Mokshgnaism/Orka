package com.Orka.authorization;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Answers every authorization question in Orka. Default deny. Implementations must agree with {@link RolePolicy}.
 */
public interface AuthorizationService {

    /** Actions the user may perform; empty when the resource is missing or the username is blank. */
    Set<Action> actions(String username, ResourceRef resource);

    boolean can(String username, Action action, ResourceRef resource);

    /**
     * Throws {@link AuthorizationException} NOT_FOUND when the resource is missing or the user cannot view it,
     * FORBIDDEN when the user can view it but lacks {@code action}.
     */
    void require(String username, Action action, ResourceRef resource);

    Set<String> usersWith(Action action, ResourceRef resource);

    /** Says that questions about all of these are about to follow, so that they can be answered together. */
    default void prepare(String username, ResourceType type, java.util.Collection<UUID> ids) {
    }

    <T> List<T> filterVisible(String username, ResourceType type, List<T> items, Function<T, UUID> idOf);
}

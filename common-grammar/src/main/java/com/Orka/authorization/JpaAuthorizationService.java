package com.Orka.authorization;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;

@Service
// A denial is an expected answer that callers turn into 403/404; it must not mark the caller's
// transaction rollback-only, or the caller's commit fails with UnexpectedRollbackException (a 500).
@Transactional(readOnly = true, noRollbackFor = AuthorizationException.class)
public class JpaAuthorizationService implements AuthorizationService {

    private final HeldRoleCollector collector;

    public JpaAuthorizationService(HeldRoleCollector collector) {
        this.collector = collector;
    }

    @Override
    public Set<Action> actions(String username, ResourceRef resource) {
        if (username == null || username.isBlank()) {
            return Set.of();
        }
        return collector.rolesByUser(resource)
                .map(byUser -> RolePolicy.actions(resource.type(), byUser.getOrDefault(username, List.of())))
                .orElse(Set.of());
    }

    @Override
    public boolean can(String username, Action action, ResourceRef resource) {
        return actions(username, resource).contains(action);
    }

    @Override
    public void require(String username, Action action, ResourceRef resource) {
        Set<Action> allowed = actions(username, resource);
        if (!allowed.contains(Action.VIEW)) {
            throw AuthorizationException.notFound(resource);
        }
        if (!allowed.contains(action)) {
            throw AuthorizationException.forbidden(action, resource);
        }
    }

    @Override
    public Set<String> usersWith(Action action, ResourceRef resource) {
        Optional<Map<String, List<HeldRole>>> byUser = collector.rolesByUser(resource);
        Set<String> users = new TreeSet<>();
        byUser.ifPresent(map -> map.forEach((username, roles) -> {
            if (RolePolicy.actions(resource.type(), roles).contains(action)) {
                users.add(username);
            }
        }));
        return users;
    }

    @Override
    public <T> List<T> filterVisible(String username, ResourceType type, List<T> items, Function<T, UUID> idOf) {
        return items.stream()
                .filter(item -> can(username, Action.VIEW, new ResourceRef(type, idOf.apply(item))))
                .toList();
    }
}

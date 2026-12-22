package com.Orka.authorization;

import com.Orka.apiContract.generated.services.ActionsRequest;
import com.Orka.apiContract.generated.services.AllowedActions;
import com.Orka.apiContract.generated.services.AuthorizationManagerGrpc;
import com.Orka.apiContract.generated.services.UsersWithRequest;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Asks AuthorizationManager instead of answering here. Used when {@code orka.authorization-manager} names its address.
 * When it cannot be reached the call fails, and nobody is let in.
 */
@Service
@Primary
@ConditionalOnExpression("!'${orka.authorization-manager:}'.isBlank()")
public class RemoteAuthorizationService implements AuthorizationService {
    private static final int AT_ONCE = 500;
    /** A list asks for the same things row by row. Only {@link #can} looks here; {@link #require} always asks. */
    private static final long REMEMBERED = Duration.ofSeconds(3).toNanos();

    private record Question(String username, ResourceRef resource) {
    }

    private record Answer(Set<Action> actions, long at) {
    }

    private final ManagedChannel channel;
    private final AuthorizationManagerGrpc.AuthorizationManagerBlockingStub stub;
    private final Map<Question, Answer> known = new ConcurrentHashMap<>();

    @Autowired
    public RemoteAuthorizationService(@Value("${orka.authorization-manager}") String address) {
        this(Grpc.newChannelBuilder(address, InsecureChannelCredentials.create()).build());
    }

    RemoteAuthorizationService(ManagedChannel channel) {
        this.channel = channel;
        this.stub = AuthorizationManagerGrpc.newBlockingStub(channel);
    }

    @PreDestroy
    void close() {
        channel.shutdown();
    }

    private AuthorizationManagerGrpc.AuthorizationManagerBlockingStub soon() {
        return stub.withDeadlineAfter(5, TimeUnit.SECONDS);
    }

    private List<Set<Action>> ask(String username, ResourceType type, List<UUID> ids) {
        if (username == null || username.isBlank()) {
            return ids.stream().map(id -> Set.<Action>of()).toList();
        }
        List<Set<Action>> all = new ArrayList<>(ids.size());
        for (int from = 0; from < ids.size(); from += AT_ONCE) {
            List<UUID> part = ids.subList(from, Math.min(ids.size(), from + AT_ONCE));
            var response = soon().actions(ActionsRequest.newBuilder().setUsername(username).setResourceType(type.name())
                    .addAllIds(part.stream().map(UUID::toString).toList()).build());
            if (response.getAllowedCount() != part.size()) {
                throw new IllegalStateException("AuthorizationManager answered " + response.getAllowedCount() + " of " + part.size() + " questions");
            }
            response.getAllowedList().forEach(allowed -> all.add(read(allowed)));
        }
        long now = System.nanoTime();
        known.values().removeIf(answer -> now - answer.at() > REMEMBERED);
        for (int i = 0; i < ids.size(); i++) {
            known.put(new Question(username, new ResourceRef(type, ids.get(i))), new Answer(all.get(i), now));
        }
        return all;
    }

    private static Set<Action> read(AllowedActions allowed) {
        Set<Action> actions = EnumSet.noneOf(Action.class);
        allowed.getActionsList().forEach(name -> actions.add(Action.valueOf(name)));
        return actions;
    }

    @Override
    public Set<Action> actions(String username, ResourceRef resource) {
        return resource.id() == null ? Set.of() : ask(username, resource.type(), List.of(resource.id())).getFirst();
    }

    @Override
    public boolean can(String username, Action action, ResourceRef resource) {
        Answer answer = resource.id() == null || username == null ? null : known.get(new Question(username, resource));
        Set<Action> allowed = answer != null && System.nanoTime() - answer.at() <= REMEMBERED ? answer.actions() : actions(username, resource);
        return allowed.contains(action);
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
        return resource.id() == null ? Set.of() : new TreeSet<>(soon().usersWith(UsersWithRequest.newBuilder().setAction(action.name())
                .setResourceType(resource.type().name()).setId(resource.id().toString()).build()).getUsernamesList());
    }

    @Override
    public void prepare(String username, ResourceType type, java.util.Collection<UUID> ids) {
        ask(username, type, ids.stream().distinct().toList());
    }

    @Override
    public <T> List<T> filterVisible(String username, ResourceType type, List<T> items, Function<T, UUID> idOf) {
        List<Set<Action>> allowed = ask(username, type, items.stream().map(idOf).toList());
        List<T> visible = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            if (allowed.get(i).contains(Action.VIEW)) {
                visible.add(items.get(i));
            }
        }
        return visible;
    }
}

package com.Orka.authorization;

import com.Orka.grpc.AuthorizationManagerService;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The client and the server talk to each other over a real connection; only what the server knows is made up. */
class RemoteAuthorizationServiceTest {
    private final AuthorizationService model = mock(AuthorizationService.class);
    private final UUID mine = UUID.randomUUID(), shown = UUID.randomUUID(), hidden = UUID.randomUUID();
    private Server server;
    private RemoteAuthorizationService remote;

    @BeforeEach
    void start() throws Exception {
        when(model.actions(any(), any())).thenReturn(Set.of());
        when(model.actions("ann", ResourceRef.workflowRun(mine))).thenReturn(EnumSet.of(Action.VIEW, Action.MANAGE_ACCESS));
        when(model.actions("ann", ResourceRef.workflowRun(shown))).thenReturn(EnumSet.of(Action.VIEW));
        when(model.usersWith(Action.VIEW, ResourceRef.taskRun(mine))).thenReturn(Set.of("ann", "bob"));
        server = ServerBuilder.forPort(0).addService(new AuthorizationManagerService(model, org.springframework.transaction.support.TransactionOperations.withoutTransaction())).build().start();
        remote = new RemoteAuthorizationService(Grpc.newChannelBuilder("localhost:" + server.getPort(), InsecureChannelCredentials.create()).build());
    }

    @AfterEach
    void stop() {
        remote.close();
        server.shutdownNow();
    }

    @Test
    void itAnswersAsTheModelDoes() {
        assertThat(remote.actions("ann", ResourceRef.workflowRun(mine))).containsExactlyInAnyOrder(Action.VIEW, Action.MANAGE_ACCESS);
        assertThat(remote.can("ann", Action.MANAGE_ACCESS, ResourceRef.workflowRun(shown))).isFalse();
        assertThat(remote.can("", Action.VIEW, ResourceRef.workflowRun(mine))).isFalse();
        assertThat(remote.usersWith(Action.VIEW, ResourceRef.taskRun(mine))).containsExactly("ann", "bob");
        remote.require("ann", Action.MANAGE_ACCESS, ResourceRef.workflowRun(mine));
        assertThatThrownBy(() -> remote.require("ann", Action.MANAGE_ACCESS, ResourceRef.workflowRun(shown))).extracting(e -> ((AuthorizationException) e).statusCode()).isEqualTo(403);
        assertThatThrownBy(() -> remote.require("ann", Action.VIEW, ResourceRef.workflowRun(hidden))).extracting(e -> ((AuthorizationException) e).statusCode()).isEqualTo(404);
    }

    @Test
    void aLongListKeepsItsOrderAndIsNotAskedAboutAgainRowByRow() {
        List<UUID> many = IntStream.range(0, 1200).mapToObj(i -> i % 3 == 0 ? mine : i % 3 == 1 ? shown : hidden).toList();
        assertThat(remote.filterVisible("ann", ResourceType.WORKFLOW_RUN, many, Function.identity())).hasSize(800).startsWith(mine, shown, mine).doesNotContain(hidden);
        clearInvocations(model);
        assertThat(remote.can("ann", Action.VIEW, ResourceRef.workflowRun(mine))).isTrue();
        verifyNoInteractions(model);
        // Whether something may be done is always asked anew.
        remote.require("ann", Action.VIEW, ResourceRef.workflowRun(mine));
        verify(model).actions(eq("ann"), any());
    }

    @Test
    void nobodyIsLetInWhileItCannotBeReached() {
        server.shutdownNow();
        assertThatThrownBy(() -> remote.require("ann", Action.VIEW, ResourceRef.workflowRun(mine)))
                .isInstanceOf(StatusRuntimeException.class).extracting(e -> ((StatusRuntimeException) e).getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE);
    }
}

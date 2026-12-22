package com.Orka.grpc;

import com.Orka.apiContract.generated.services.*;
import com.Orka.authorization.Action;
import com.Orka.authorization.AuthorizationService;
import com.Orka.authorization.ResourceRef;
import com.Orka.authorization.ResourceType;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.grpc.server.service.GrpcService;
import org.springframework.transaction.support.TransactionOperations;

import java.util.UUID;
import java.util.function.Supplier;

/** Serves the authorization model of common-grammar to the other services. */
@Slf4j
@GrpcService
public class AuthorizationManagerService extends AuthorizationManagerGrpc.AuthorizationManagerImplBase {
    private final AuthorizationService authorization;
    private final TransactionOperations transactions;

    /** By name: the setting that makes the others ask this service is seen here too, and it would ask itself for ever. */
    public AuthorizationManagerService(@Qualifier("jpaAuthorizationService") AuthorizationService authorization, TransactionOperations transactions) {
        this.transactions = transactions;
        this.authorization = authorization;
    }

    @Override
    public void actions(ActionsRequest request, StreamObserver<ActionsResponse> observer) {
        // In one transaction, so that what many of them have in common is read once.
        answer(observer, () -> transactions.execute(status -> {
            ResourceType type = ResourceType.valueOf(request.getResourceType());
            ActionsResponse.Builder response = ActionsResponse.newBuilder();
            for (String id : request.getIdsList()) {
                response.addAllowed(AllowedActions.newBuilder().addAllActions(
                        authorization.actions(request.getUsername(), new ResourceRef(type, UUID.fromString(id))).stream().map(Action::name).toList()));
            }
            return response.build();
        }));
    }

    @Override
    public void usersWith(UsersWithRequest request, StreamObserver<UsersWithResponse> observer) {
        answer(observer, () -> UsersWithResponse.newBuilder().addAllUsernames(authorization.usersWith(Action.valueOf(request.getAction()),
                new ResourceRef(ResourceType.valueOf(request.getResourceType()), UUID.fromString(request.getId())))).build());
    }

    private static <T> void answer(StreamObserver<T> observer, Supplier<T> work) {
        T result;
        try {
            result = work.get();
        } catch (IllegalArgumentException e) {
            observer.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
            return;
        } catch (RuntimeException e) {
            log.error("Call failed", e);
            observer.onError(Status.INTERNAL.withDescription("something went wrong in AuthorizationManager").asRuntimeException());
            return;
        }
        observer.onNext(result);
        observer.onCompleted();
    }
}

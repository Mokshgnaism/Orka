package com.Orka.grpc.client;

import io.grpc.StatusRuntimeException;

public final class GrpcStatusMapper {

    private GrpcStatusMapper() {
    }

    public static int httpStatus(StatusRuntimeException e) {
        return switch (e.getStatus().getCode()) {
            case INVALID_ARGUMENT -> 400;
            case NOT_FOUND -> 404;
            case PERMISSION_DENIED -> 403;
            case UNAUTHENTICATED -> 401;
            case FAILED_PRECONDITION, ABORTED -> 409;
            case UNAVAILABLE, DEADLINE_EXCEEDED -> 503;
            default -> 500;
        };
    }
}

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
            default -> 500;
        };
    }
}

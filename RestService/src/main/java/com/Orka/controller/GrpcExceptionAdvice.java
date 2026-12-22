package com.Orka.controller;

import com.Orka.apiContract.generated.ProtoHttpResponse;
import com.Orka.grpc.client.GrpcStatusMapper;
import io.grpc.StatusRuntimeException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Objects;

/**
 * A gRPC failure from DefinitionManager or RunManager used to escape the controller, reach the
 * blocked /error page and come back as a bare 403. Map it to its HTTP meaning instead.
 */
@Slf4j
@RestControllerAdvice
public class GrpcExceptionAdvice {

    @ExceptionHandler(StatusRuntimeException.class)
    public ResponseEntity<ProtoHttpResponse> handle(StatusRuntimeException e) {
        int status = GrpcStatusMapper.httpStatus(e);
        if (status >= 500) {
            log.error("Backend call failed: {}", e.getStatus(), e);
        }
        String message = Objects.toString(e.getStatus().getDescription(), e.getStatus().getCode().name());
        ProtoHttpResponse body = ProtoHttpResponse.newBuilder().setStatusCode(status).setError(message).build();
        return ResponseEntity.status(status).body(body);
    }
}

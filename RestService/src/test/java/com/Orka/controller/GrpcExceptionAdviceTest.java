package com.Orka.controller;

import com.Orka.apiContract.generated.ProtoHttpResponse;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class GrpcExceptionAdviceTest {

    private final GrpcExceptionAdvice advice = new GrpcExceptionAdvice();

    @Test
    void unknownBackendFailureIsA500WithAMessageNotA403() {
        ResponseEntity<ProtoHttpResponse> response =
                advice.handle(Status.UNKNOWN.withDescription("boom").asRuntimeException());

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().getStatusCode()).isEqualTo(500);
        assertThat(response.getBody().getError()).isNotBlank().doesNotContain("boom");
    }

    @Test
    void backendStatusCodesKeepTheirHttpMeaning() {
        assertThat(advice.handle(Status.INVALID_ARGUMENT.asRuntimeException()).getStatusCode().value()).isEqualTo(400);
        assertThat(advice.handle(Status.NOT_FOUND.asRuntimeException()).getStatusCode().value()).isEqualTo(404);
        assertThat(advice.handle(Status.NOT_FOUND.withDescription("no such run").asRuntimeException()).getBody().getError()).isEqualTo("no such run");
        assertThat(advice.handle(Status.UNAVAILABLE.withDescription("rm down").asRuntimeException()).getBody().getError())
                .contains("Try again").doesNotContain("rm down");
    }
}

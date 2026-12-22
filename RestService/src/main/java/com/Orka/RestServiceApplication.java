package com.Orka;

import com.Orka.apiContract.generated.services.DefinitionManagerGrpc;
import com.Orka.apiContract.generated.services.RunManagerGrpc;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.grpc.client.ImportGrpcClients;

// Without the exclusion Spring makes up a user with a password of its own at every start.
@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication(exclude = org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration.class)
@ImportGrpcClients(
        target = "definition-manager",
        types = DefinitionManagerGrpc.DefinitionManagerBlockingStub.class
)
@ImportGrpcClients(
        target = "run-manager",
        types = RunManagerGrpc.RunManagerBlockingStub.class
)
public class RestServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RestServiceApplication.class, args);
    }
}

package com.Orka.controller.RestBlueprintController;

import com.Orka.grpc.client.DefinitionManagerClient;
import com.Orka.grpc.client.GrpcStatusMapper;
import io.grpc.StatusRuntimeException;
import com.Orka.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.Orka.apiContract.generated.*;

import java.util.Objects;

@RestController
public class RestDefinitionController {
    private final DefinitionManagerClient definitionManagerClient;

    public RestDefinitionController(DefinitionManagerClient definitionManagerClient) {
        this.definitionManagerClient = definitionManagerClient;
    }

    @PostMapping("/create/workflowDefinition")
    public ResponseEntity<CreateWorkflowDefinitionResponse> createWorkflowDefinition(@RequestBody CreateWorkflowDefinitionRequest createWorkflowDefinitionRequest) {
        String username = currentUsername();
        CreateWorkflowDefinitionRequest request = createWorkflowDefinitionRequest.toBuilder()
                .setUsername(username)
                .setCreatorName(username)
                .build();
        try {
            return ResponseEntity.ok(definitionManagerClient.createWorkflowDefinition(request));
        } catch (StatusRuntimeException e) {
            if (GrpcStatusMapper.httpStatus(e) >= 500) {
                throw e; // GrpcExceptionAdvice answers
            }
            return ResponseEntity.status(GrpcStatusMapper.httpStatus(e))
                    .body(CreateWorkflowDefinitionResponse.newBuilder().setJson(String.valueOf(e.getStatus().getDescription())).build());
        }
    }

    private static String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return ((User) auth.getPrincipal()).getUsername();
    }

    /** One definition in full, as it was submitted. GrpcExceptionAdvice turns NOT_FOUND into 404. */
    @GetMapping("/api/definition/workflowdefinitions/{id}")
    public ResponseEntity<GetWorkflowDefinitionResponse> getWorkflowDefinition(@PathVariable String id) {
        return ResponseEntity.ok(definitionManagerClient.getWorkflowDefinition(
                GetWorkflowDefinitionRequest.newBuilder().setId(id).setUsername(currentUsername()).build()));
    }

    /** Who else may see, start or manage the workflow, in all its versions. Replaces what was there. */
    @PutMapping("/api/definition/workflowdefinitions/{id}/access")
    public ResponseEntity<com.Orka.apiContract.generated.WorkflowDefinitionDTO> access(@PathVariable String id, @RequestBody com.Orka.apiContract.generated.UpdateWorkflowAccessRequest request) {
        return ResponseEntity.ok(definitionManagerClient.updateAccess(request.toBuilder().setId(id).setUsername(currentUsername()).build()));
    }

    /** Pause and schedule, for all versions of the workflow. Fields that are left out stay as they are. */
    @PostMapping("/api/definition/workflowdefinitions/{id}/settings")
    public ResponseEntity<com.Orka.apiContract.generated.WorkflowDefinitionDTO> settings(@PathVariable String id, @RequestBody com.Orka.apiContract.generated.UpdateWorkflowSettingsRequest request) {
        return ResponseEntity.ok(definitionManagerClient.updateSettings(request.toBuilder().setId(id).setUsername(currentUsername()).build()));
    }

    @PostMapping("/api/definition/workflowdefinitions")
    public ResponseEntity<GetAllWorkflowDefinitionsResponse> getAllWorkflowDefintions(){
        var req = GetAllWorkflowDefinitionsRequest.newBuilder().setUsername(currentUsername()).build();
        GetAllWorkflowDefinitionsResponse response = definitionManagerClient.getAllWorkflowDefinitions(req);

        return ResponseEntity.status(200).body(response);
    }

}

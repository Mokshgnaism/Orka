package com.Orka.controller.RestRunController;

import com.Orka.apiContract.generated.*;
import com.Orka.grpc.client.RunManagerClient;
import com.Orka.user.User;
import lombok.NonNull;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.security.ProtectionDomain;
import java.util.Objects;

@RestController
public class RestRunController {
    private final RunManagerClient runManagerClient;
    public RestRunController(RunManagerClient runManagerClient) {
        this.runManagerClient = runManagerClient;
    }
    @PostMapping("/api/run/startWorkflow")
    public ResponseEntity<StartWorkflowRunResponse> startWorkflow(@RequestBody StartWorkflowRunRequest request) {
        StartWorkflowRunResponse response = runManagerClient.startWorkflowRun(
                request.toBuilder().setUsername(currentUser().getUsername()).build());
        int status = response.hasHttpResponse() ? response.getHttpResponse().getStatusCode() : 200;
        return ResponseEntity.status(status).body(response);
    }
    @PostMapping("/api/run/provideInput")
    public ResponseEntity<ProtoHttpResponse>provideInput(@RequestBody ProvideInputRequest request){
        ProvideInputResponse response = runManagerClient.provideInput(
                request.toBuilder().setUsername(currentUser().getUsername()).build());
        return ResponseEntity.status(response.getHttpResponse().getStatusCode()).body(response.getHttpResponse());
    }

    @GetMapping("/api/run/tasks")
    public ResponseEntity<GetAllTaskRunsResponse> getAllTaskRuns(@RequestParam(defaultValue = "") String workflow) {
        User user = currentUser();

        var request = GetAllTaskRunsRequest.newBuilder().setUsername(user.getUsername()).setWorkflowDefinitionId(workflow).build();

         GetAllTaskRunsResponse response =  runManagerClient.getAllTaskRuns(request);
         return ResponseEntity.ok().body(response);
    }

    @GetMapping("/api/run/workflows")
    public ResponseEntity<GetAllWorkflowRunsResponse> getAllWorkflowRuns(@RequestParam(defaultValue = "") String workflow) {
        User user = currentUser();
        var request = GetAllWorkflowRunsRequest.newBuilder().setUsername(user.getUsername()).setWorkflowDefinitionId(workflow).build();

        GetAllWorkflowRunsResponse response = runManagerClient.getAllWorkflowRuns(request);

        return ResponseEntity.ok().body(response);
    }


    @GetMapping("/api/run/task/{id}")
    public ResponseEntity<GetSingleTaskRunResponse>getSingleTaskRun(@PathVariable String id){
        User user = currentUser();
        var request = GetSingleTaskRunRequest.newBuilder().setId(id).setUsername(user.getUsername()).build();
        GetSingleTaskRunResponse response = runManagerClient.getTaskRunById(request);
        int statusCode = response.getHttpResponse().getStatusCode();
        return ResponseEntity.status(statusCode).body(response);
    }

    @GetMapping("/api/run/workflow/{id}")
    public ResponseEntity<GetSingleWorkflowRunResponse>getSingleWorkflowRun(@PathVariable String id){
        User user = currentUser();
        var request = GetSingleWorkflowRunRequest.newBuilder().setId(id).setUsername(user.getUsername()).build();
        GetSingleWorkflowRunResponse response = runManagerClient.getWorkflowRunById(request);
        int statusCode = response.getHttpResponse().getStatusCode();
        return ResponseEntity.status(statusCode).body(response);
    }

    @PostMapping("/api/run/workflow/{id}/cancel")
    public ResponseEntity<ProtoHttpResponse> cancel(@PathVariable String id) {
        return answer(runManagerClient.cancel(action(id)));
    }

    /** Does the state a task halted in again; a failed run goes on. */
    @PostMapping("/api/run/task/{id}/retry")
    public ResponseEntity<ProtoHttpResponse> retry(@PathVariable String id) {
        return answer(runManagerClient.retry(action(id)));
    }

    public record Assignees(java.util.List<String> assignees) {
    }

    /** Gives a task to these people and nobody else. */
    @PutMapping("/api/run/task/{id}/assignees")
    public ResponseEntity<ProtoHttpResponse> assign(@PathVariable String id, @RequestBody Assignees body) {
        return answer(runManagerClient.assign(AssignTaskRequest.newBuilder().setId(id).setUsername(currentUser().getUsername())
                .addAllAssignees(body.assignees() == null ? java.util.List.of() : body.assignees().stream().filter(name -> name != null && !name.isBlank()).map(String::strip).toList()).build()));
    }

    /** What the scripts of a task printed, also while they run. */
    @GetMapping("/api/run/task/{id}/logs")
    public ResponseEntity<TaskRunLogs> logs(@PathVariable String id) {
        TaskRunLogs logs = runManagerClient.logs(action(id));
        return ResponseEntity.status(logs.getHttpResponse().getStatusCode()).body(logs);
    }

    private static RunActionRequest action(String id) {
        return RunActionRequest.newBuilder().setId(id).setUsername(currentUser().getUsername()).build();
    }

    private static ResponseEntity<ProtoHttpResponse> answer(RunActionResponse response) {
        return ResponseEntity.status(response.getHttpResponse().getStatusCode()).body(response.getHttpResponse());
    }

    private static User currentUser() {
        return (User) Objects.requireNonNull(SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
    }
}
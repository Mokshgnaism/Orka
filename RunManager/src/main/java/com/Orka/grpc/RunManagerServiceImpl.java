package com.Orka.grpc;

import com.Orka.apiContract.generated.*;
import com.Orka.apiContract.generated.ProvideInputResponse;
import com.Orka.apiContract.generated.StartWorkflowRunRequest;
import com.Orka.apiContract.generated.StartWorkflowRunResponse;
import com.Orka.apiContract.generated.services.RunManagerGrpc;
import com.Orka.service.RunControlService;
import com.Orka.service.TaskRunService;
import com.Orka.service.WorkflowRunService;
import io.grpc.stub.StreamObserver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.grpc.server.service.GrpcService;
@GrpcService
@Slf4j
public class RunManagerServiceImpl extends RunManagerGrpc.RunManagerImplBase {
    private final WorkflowRunService workflowRunService;
    private final TaskRunService taskRunService;
    private final RunControlService runControlService;

    public RunManagerServiceImpl(WorkflowRunService workflowRunService, TaskRunService taskRunService, RunControlService runControlService) {
        this.workflowRunService = workflowRunService;
        this.taskRunService = taskRunService;
        this.runControlService = runControlService;
    }

    /** A raw exception reaches the caller as UNKNOWN without a message, and one that is not answered at all keeps it waiting. */
    private static <T> void answer(StreamObserver<T> observer, java.util.function.Supplier<T> work) {
        T result;
        try {
            result = work.get();
        } catch (io.grpc.StatusRuntimeException e) {
            // From AuthorizationManager, when that is asked.
            log.warn("Call failed: {}", e.getStatus());
            observer.onError(e);
            return;
        } catch (Exception e) {
            log.error("Call failed", e);
            observer.onError(io.grpc.Status.INTERNAL.withDescription("something went wrong in RunManager").withCause(e).asRuntimeException());
            return;
        }
        observer.onNext(result);
        observer.onCompleted();
    }

    @Override
    public void startWorkflowRun(StartWorkflowRunRequest request, StreamObserver<StartWorkflowRunResponse> observer) {
        answer(observer, () -> workflowRunService.startWorkflowRun(request));
    }

    @Override
    public void provideInput(ProvideInputRequest request, StreamObserver<ProvideInputResponse> observer) {
        answer(observer, () -> taskRunService.provideInput(request));
    }

    @Override
    public void getAllWorkflowRuns(GetAllWorkflowRunsRequest request, StreamObserver<GetAllWorkflowRunsResponse> observer) {
        answer(observer, () -> workflowRunService.getAllWorkflowRuns(request.getUsername()));
    }

    @Override
    public void getAllTaskRuns(GetAllTaskRunsRequest request, StreamObserver<GetAllTaskRunsResponse> observer) {
        answer(observer, () -> taskRunService.getAllTaskRuns(request.getUsername()));
    }

    @Override
    public void getTaskRunById(GetSingleTaskRunRequest request, StreamObserver<GetSingleTaskRunResponse> observer) {
        answer(observer, () -> taskRunService.getTaskRunById(request.getId(), request.getUsername()));
    }

    @Override
    public void getWorkflowRunById(GetSingleWorkflowRunRequest request, StreamObserver<GetSingleWorkflowRunResponse> observer) {
        answer(observer, () -> workflowRunService.getWorkflowRunById(request, request.getUsername()));
    }

    @Override
    public void cancelWorkflowRun(RunActionRequest request, StreamObserver<RunActionResponse> observer) {
        answer(observer, () -> runControlService.cancel(request));
    }

    @Override
    public void retryTaskRun(RunActionRequest request, StreamObserver<RunActionResponse> observer) {
        answer(observer, () -> runControlService.retry(request));
    }

    @Override
    public void assignTaskRun(AssignTaskRequest request, StreamObserver<RunActionResponse> observer) {
        answer(observer, () -> runControlService.assign(request));
    }

    @Override
    public void getTaskRunLogs(RunActionRequest request, StreamObserver<TaskRunLogs> observer) {
        answer(observer, () -> runControlService.logs(request));
    }
}

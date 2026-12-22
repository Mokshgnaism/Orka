package com.Orka.grpc;

import com.Orka.apiContract.generated.*;
import com.Orka.apiContract.generated.ProvideInputResponse;
import com.Orka.apiContract.generated.StartWorkflowRunRequest;
import com.Orka.apiContract.generated.StartWorkflowRunResponse;
import com.Orka.apiContract.generated.services.RunManagerGrpc;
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

    public RunManagerServiceImpl(WorkflowRunService workflowRunService, TaskRunService taskRunService) {
        this.workflowRunService = workflowRunService;
        this.taskRunService = taskRunService;
    }

    @Override
    public void startWorkflowRun(StartWorkflowRunRequest request,
                                 StreamObserver<StartWorkflowRunResponse> responseObserver) {

        try {
            responseObserver.onNext(workflowRunService.startWorkflowRun(request));
            responseObserver.onCompleted();

        } catch (Exception e) {

            e.printStackTrace();

            responseObserver.onError(
                    io.grpc.Status.INTERNAL
                            .withDescription(e.getMessage())
                            .withCause(e)
                            .asRuntimeException());
        }
    }

    @Override
    public void provideInput(ProvideInputRequest request, StreamObserver<ProvideInputResponse>streamObserver){
        ProvideInputResponse response = taskRunService.provideInput(request);
        streamObserver.onNext(response);
        streamObserver.onCompleted();
    }

    @Override
    public void getAllWorkflowRuns(GetAllWorkflowRunsRequest request, StreamObserver<GetAllWorkflowRunsResponse> responseObserver) {
        try{
            responseObserver.onNext(workflowRunService.getAllWorkflowRuns(request.getUsername()));
            responseObserver.onCompleted();
        }
        catch (Exception e){
            log.error(e.getMessage(), e);
            responseObserver.onError(e);
        }
    }


    @Override
    public void getAllTaskRuns(GetAllTaskRunsRequest request, StreamObserver<GetAllTaskRunsResponse> responseObserver) {
        GetAllTaskRunsResponse response = taskRunService.getAllTaskRuns(request.getUsername());
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void getTaskRunById(GetSingleTaskRunRequest request, StreamObserver<GetSingleTaskRunResponse> responseObserver) {
        GetSingleTaskRunResponse response = taskRunService.getTaskRunById(request.getId(),request.getUsername());
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void getWorkflowRunById(GetSingleWorkflowRunRequest request, StreamObserver<GetSingleWorkflowRunResponse> responseObserver) {
        try{
            GetSingleWorkflowRunResponse response = workflowRunService.getWorkflowRunById(request,request.getUsername());
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        }catch (Exception e){
            e.printStackTrace();
            responseObserver.onError(e);
        }

    }
}

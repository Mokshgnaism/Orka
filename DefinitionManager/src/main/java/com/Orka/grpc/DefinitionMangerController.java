package com.Orka.grpc;
import com.Orka.apiContract.generated.*;
import com.Orka.apiContract.generated.services.DefinitionManagerGrpc;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.service.DefinitionManagerService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.grpc.server.service.GrpcService;

@Slf4j
@GrpcService
public class DefinitionMangerController
        extends DefinitionManagerGrpc.DefinitionManagerImplBase {
    private final DefinitionManagerService definitionManagerService;


    public DefinitionMangerController(WorkflowDefinitionRepository workflowDefinitionRepository, DefinitionManagerService definitionManagerService) {
        super();
        this.definitionManagerService = definitionManagerService;
    }
//    rpc GetAllWorkflowDefinitions(getAllWorkflowDefinitionsRequest)
//    returns (getAllWorkflowDefinitionsResponse);
    @Override
    public void createWorkflowDefinition(
            CreateWorkflowDefinitionRequest request,
            StreamObserver<CreateWorkflowDefinitionResponse> responseObserver)
    {
        try {
            definitionManagerService.createWorkflowDefinition(request, responseObserver);
        } catch (Exception e) {
            // The commit itself failed, so the service has not answered yet.
            log.error("createWorkflowDefinition failed", e);
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).withCause(e).asRuntimeException());
        }
    }

    @Override
    public void updateWorkflowSettings(com.Orka.apiContract.generated.UpdateWorkflowSettingsRequest request, StreamObserver<com.Orka.apiContract.generated.WorkflowDefinitionDTO> responseObserver) {
        try {
            var response = definitionManagerService.updateSettings(request);
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (io.grpc.StatusRuntimeException e) {
            responseObserver.onError(e);
        } catch (Exception e) {
            log.error("updateWorkflowSettings failed", e);
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).withCause(e).asRuntimeException());
        }
    }

    @Override
    public void updateWorkflowAccess(com.Orka.apiContract.generated.UpdateWorkflowAccessRequest request, StreamObserver<com.Orka.apiContract.generated.WorkflowDefinitionDTO> responseObserver) {
        try {
            var response = definitionManagerService.updateAccess(request);
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (io.grpc.StatusRuntimeException e) {
            responseObserver.onError(e);
        } catch (Exception e) {
            log.error("updateWorkflowAccess failed", e);
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).withCause(e).asRuntimeException());
        }
    }

    @Override
    public void getWorkflowDefinition(GetWorkflowDefinitionRequest request, StreamObserver<GetWorkflowDefinitionResponse> responseObserver) {
        try {
            GetWorkflowDefinitionResponse response = definitionManagerService.getWorkflowDefinition(request);
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (io.grpc.StatusRuntimeException e) {
            responseObserver.onError(e);
        } catch (Exception e) {
            log.error("getWorkflowDefinition failed", e);
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).withCause(e).asRuntimeException());
        }
    }

    @Override
    public void getAllWorkflowDefinitions(
            GetAllWorkflowDefinitionsRequest request,
            StreamObserver<GetAllWorkflowDefinitionsResponse>responseObserver
    ){
        try{
            definitionManagerService.getAllWorkflowDefinitions(responseObserver,request.getUsername());
        }
        catch (io.grpc.StatusRuntimeException e) {
            responseObserver.onError(e);
        }
        catch(Exception e){
            // A raw exception reaches the client as UNKNOWN with no message; wrap it in a status.
            log.error("getAllWorkflowDefinitions failed", e);
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).withCause(e).asRuntimeException());
        }
    }


}
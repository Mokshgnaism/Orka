package com.Orka.grpc.client;

import com.Orka.apiContract.generated.CreateWorkflowDefinitionRequest;
import com.Orka.apiContract.generated.CreateWorkflowDefinitionResponse;
import com.Orka.apiContract.generated.GetAllWorkflowDefinitionsRequest;
import com.Orka.apiContract.generated.GetAllWorkflowDefinitionsResponse;
import com.Orka.apiContract.generated.services.DefinitionManagerGrpc;
import org.springframework.stereotype.Service;

@Service
public class DefinitionManagerClient {
    private final DefinitionManagerGrpc.DefinitionManagerBlockingStub stub;

    public DefinitionManagerClient(DefinitionManagerGrpc.DefinitionManagerBlockingStub stub) {
        this.stub = stub;
    }
    public CreateWorkflowDefinitionResponse createWorkflowDefinition(CreateWorkflowDefinitionRequest request){
        return stub.createWorkflowDefinition(request);
    }

    public com.Orka.apiContract.generated.GetWorkflowDefinitionResponse getWorkflowDefinition(com.Orka.apiContract.generated.GetWorkflowDefinitionRequest request){
        return stub.getWorkflowDefinition(request);
    }

    public GetAllWorkflowDefinitionsResponse getAllWorkflowDefinitions(GetAllWorkflowDefinitionsRequest request){
        return stub.getAllWorkflowDefinitions(request);
    }

    public com.Orka.apiContract.generated.WorkflowDefinitionDTO updateSettings(com.Orka.apiContract.generated.UpdateWorkflowSettingsRequest request){
        return stub.updateWorkflowSettings(request);
    }

    public com.Orka.apiContract.generated.WorkflowDefinitionDTO updateAccess(com.Orka.apiContract.generated.UpdateWorkflowAccessRequest request){
        return stub.updateWorkflowAccess(request);
    }
}

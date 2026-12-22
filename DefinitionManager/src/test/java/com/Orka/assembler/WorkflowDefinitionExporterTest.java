package com.Orka.assembler;

import com.Orka.apiContract.generated.CreateWorkflowDefinitionRequest;
import com.google.protobuf.util.JsonFormat;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkflowDefinitionExporterTest {
    /** A definition with every kind of condition, reference and grant comes out as it went in. */
    @Test
    void exportingUndoesAssembling() throws Exception {
        CreateWorkflowDefinitionRequest.Builder given = CreateWorkflowDefinitionRequest.newBuilder();
        JsonFormat.parser().ignoringUnknownFields().merge(Files.readString(Path.of("src/test/resources/everything.json")), given);
        CreateWorkflowDefinitionRequest exported = WorkflowDefinitionExporter.export(WorkflowDefinitionAssembler.assembleWorkflowDefinition(given.setUsername("owner").build()));
        assertEquals(JsonFormat.printer().print(given.clearUsername().clearCreatorName()), JsonFormat.printer().print(exported));
        assertTrue(exported.getTaskDefinitionsCount() > 1);
    }
}

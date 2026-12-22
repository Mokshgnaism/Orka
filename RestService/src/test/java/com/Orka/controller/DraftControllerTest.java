package com.Orka.controller;

import com.Orka.entities.definition.WorkflowDraft;
import com.Orka.repository.WorkflowDraftRepository;
import com.Orka.user.User;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DraftControllerTest {
    private final WorkflowDraftRepository drafts = mock(WorkflowDraftRepository.class);
    private final DraftController controller = new DraftController(drafts);
    private final User ann = User.builder().username("ann").build(), bob = User.builder().username("bob").build();

    @Test
    void nobodyCanWriteOverTheDraftOfSomeoneElse() {
        UUID id = UUID.randomUUID();
        assertThat(controller.save(ann, id, new DraftController.Draft("n", "{}")).getStatusCode().value()).isEqualTo(200);
        WorkflowDraft hers = new WorkflowDraft();
        hers.setId(id);
        hers.setOwner("ann");
        hers.setDocument("{}");
        when(drafts.findById(id)).thenReturn(Optional.of(hers));

        assertThat(controller.save(bob, id, new DraftController.Draft("n", "his")).getStatusCode().value()).isEqualTo(404);
        assertThat(hers.getDocument()).isEqualTo("{}");
        verify(drafts, times(1)).save(any());
    }

    @Test
    void aDraftThatIsFarTooBigIsRefused() {
        String big = "x".repeat(DraftController.MAX_CHARACTERS + 1);
        assertThat(controller.save(ann, UUID.randomUUID(), new DraftController.Draft("n", big)).getStatusCode().value()).isEqualTo(400);
    }
}

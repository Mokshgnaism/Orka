package com.Orka.service;

import com.Orka.repository.WorkflowRunRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RunSweeperTest {
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final WorkflowRunEngine engine = mock(WorkflowRunEngine.class);

    @Test
    void aBrokenRunIsEndedABusyOneIsLeftForLaterAndTheRestAreLookedAt() {
        UUID broken = UUID.randomUUID(), busy = UUID.randomUUID(), fine = UUID.randomUUID();
        when(runs.findUnsettled(any())).thenReturn(List.of(broken, busy, fine));
        doThrow(new IllegalArgumentException("Unknown condition")).when(engine).recover(broken);
        doThrow(new CannotAcquireLockException("busy")).when(engine).recover(busy);

        new RunSweeper(runs, mock(com.Orka.repository.StateRunRepository.class), engine).sweep();

        verify(engine).giveUp(eq(broken), any());
        verify(engine, never()).giveUp(eq(busy), any());
        verify(engine).recover(fine);
    }
}

package com.Orka.service;

import com.Orka.repository.StateRunRepository;
import com.Orka.repository.WorkflowRunRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Runs move when a message arrives, and a message can get lost: Kafka may be down at the wrong moment. So runs in
 * which something is overdue are looked at again from time to time. For a run with nothing to do that changes nothing.
 */
@Slf4j
@Service
public class RunSweeper {
    private final WorkflowRunRepository workflowRuns;
    private final WorkflowRunEngine engine;

    private final StateRunRepository stateRuns;

    public RunSweeper(WorkflowRunRepository workflowRuns, StateRunRepository stateRuns, WorkflowRunEngine engine) {
        this.stateRuns = stateRuns;
        this.workflowRuns = workflowRuns;
        this.engine = engine;
    }

    @Scheduled(initialDelay = 20_000, fixedDelay = 5_000)
    public void timeOut() {
        for (UUID stateRunId : stateRuns.findOverdue(Instant.now())) {
            try {
                stateRuns.findWorkflowRunId(stateRunId).ifPresent(runId -> engine.timeOut(runId, stateRunId));
            } catch (RuntimeException e) {
                log.warn("State run {} is overdue but could not be ended: {}", stateRunId, e.toString());
            }
        }
    }

    @Scheduled(initialDelayString = "${orka.sweep-ms:60000}", fixedDelayString = "${orka.sweep-ms:60000}")
    public void sweep() {
        // Newer ones are left to their messages, which are probably still on their way.
        for (UUID id : workflowRuns.findUnsettled(Instant.now().minus(Duration.ofSeconds(20)))) {
            try {
                engine.recover(id);
            } catch (IllegalArgumentException | IllegalStateException | NoSuchElementException e) {
                // The run itself is broken, so it would fail the same way every time.
                log.warn("Workflow run {} cannot go on: {}", id, e.toString());
                engine.giveUp(id, e.getMessage());
            } catch (RuntimeException e) {
                // For example the database was busy. One run must not keep the others from being looked at.
                log.warn("Workflow run {} could not be looked at: {}", id, e.toString());
            }
        }
    }
}

package com.Orka.service;

import com.Orka.apiContract.generated.StartWorkflowRunRequest;
import com.Orka.apiContract.generated.StartWorkflowRunResponse;
import com.Orka.entities.definition.WorkflowDefinition;
import com.Orka.entities.definition.WorkflowSettings;
import com.Orka.repository.WorkflowDefinitionRepository;
import com.Orka.repository.WorkflowRunRepository;
import com.Orka.repository.WorkflowSettingsRepository;
import com.Orka.util.CronSchedule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Starts the newest version of a workflow at the times of its schedule. Times missed while Orka was off are made up for by one run. */
@Slf4j
@Service
public class WorkflowScheduler {
    /** Runs that wait for people can pile up; stop adding to the pile at some point. */
    static final int MAX_OPEN = 16;

    private final WorkflowSettingsRepository settings;
    private final WorkflowDefinitionRepository definitions;
    private final WorkflowRunRepository runs;
    private final WorkflowRunService service;
    private final TransactionTemplate transactions;

    public WorkflowScheduler(WorkflowSettingsRepository settings, WorkflowDefinitionRepository definitions, WorkflowRunRepository runs,
                             WorkflowRunService service, TransactionTemplate transactions) {
        this.settings = settings;
        this.definitions = definitions;
        this.runs = runs;
        this.service = service;
        this.transactions = transactions;
    }

    @Scheduled(initialDelay = 15_000, fixedDelay = 5_000)
    public void startDue() {
        UUID due;
        while ((due = transactions.execute(status -> claim(Instant.now()))) != null) {
            UUID id = due;
            String problem;
            try {
                problem = transactions.execute(status -> settings.findById(id).map(this::start).orElse(null));
            } catch (RuntimeException e) {
                log.error("Scheduled run for {} failed to start", id, e);
                problem = "it could not be started";
            }
            String told = problem;
            transactions.executeWithoutResult(status -> settings.findById(id).ifPresent(entry -> entry.setProblem(told)));
        }
    }

    /** Moves the schedule on before starting the run: a workflow that cannot be started must not be tried over and over. */
    UUID claim(Instant now) {
        WorkflowSettings entry = settings.lockDue(now).orElse(null);
        if (entry == null) {
            return null;
        }
        entry.setNextRunAt(CronSchedule.next(entry.getCron(), entry.getZone(), now));
        return entry.getId();
    }

    /** @return why no run was started, or null */
    String start(WorkflowSettings entry) {
        List<WorkflowDefinition> versions = definitions.findVersions(entry.getCreatorName(), entry.getName());
        if (versions.isEmpty()) {
            return "the workflow no longer exists";
        }
        if (runs.countOpenScheduled(entry.getCreatorName(), entry.getName()) >= MAX_OPEN) {
            return MAX_OPEN + " scheduled runs have not ended yet";
        }
        StartWorkflowRunResponse response = service.startWorkflowRun(StartWorkflowRunRequest.newBuilder()
                .setId(versions.getFirst().getId().toString()).setUsername(entry.getScheduledBy()).build(), true);
        return response.getHttpResponse().getStatusCode() == 200 ? null : response.getError();
    }
}

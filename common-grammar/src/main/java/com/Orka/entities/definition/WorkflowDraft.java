package com.Orka.entities.definition;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A workflow someone is still drawing. Only they can see it. */
@Entity
@Table(name = "workflow_draft", indexes = @Index(name = "workflow_draft_owner", columnList = "owner, updatedAt"))
@Getter
@Setter
@NoArgsConstructor
public class WorkflowDraft {
    /** Chosen by the browser, so that saving twice does not make two drafts. */
    @Id
    private UUID id;
    @Column(nullable = false)
    private String owner;
    @Column(columnDefinition = "text", nullable = false)
    private String name;
    /** What the builder saved. Orka does not look inside. */
    @Column(columnDefinition = "text", nullable = false)
    private String document;
    @Column(nullable = false)
    private Instant updatedAt;
}

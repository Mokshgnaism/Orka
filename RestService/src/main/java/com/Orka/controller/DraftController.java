package com.Orka.controller;

import com.Orka.entities.definition.WorkflowDraft;
import com.Orka.repository.WorkflowDraftRepository;
import com.Orka.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The workflows someone is still drawing. Everybody only ever sees their own. */
@RestController
@RequestMapping("/api/drafts")
public class DraftController {
    static final int MAX_CHARACTERS = 2_000_000;
    static final int MAX_DRAFTS = 200;
    private final WorkflowDraftRepository drafts;

    public DraftController(WorkflowDraftRepository drafts) {
        this.drafts = drafts;
    }

    public record Item(UUID id, String name, String updatedAt) {
    }

    public record Draft(String name, String document) {
    }

    @GetMapping
    public Map<String, List<Item>> list(@AuthenticationPrincipal User user) {
        return Map.of("drafts", drafts.summaries(user.getUsername()).stream()
                .map(draft -> new Item(draft.id(), draft.name(), draft.updatedAt().toString())).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Draft> get(@AuthenticationPrincipal User user, @PathVariable UUID id) {
        return drafts.findByIdAndOwner(id, user.getUsername()).map(draft -> ResponseEntity.ok(new Draft(draft.getName(), draft.getDocument())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<Map<String, String>> save(@AuthenticationPrincipal User user, @PathVariable UUID id, @RequestBody Draft body) {
        if (body.name() == null || body.document() == null || body.document().length() > MAX_CHARACTERS) {
            return refuse(HttpStatus.BAD_REQUEST, "This draft cannot be saved: it is empty or too big.");
        }
        WorkflowDraft draft = drafts.findById(id).orElse(null);
        if (draft == null) {
            if (drafts.countByOwner(user.getUsername()) >= MAX_DRAFTS) {
                return refuse(HttpStatus.CONFLICT, "You have " + MAX_DRAFTS + " drafts. Delete some first.");
            }
            draft = new WorkflowDraft();
            draft.setId(id);
            draft.setOwner(user.getUsername());
        } else if (!draft.getOwner().equals(user.getUsername())) {
            return refuse(HttpStatus.NOT_FOUND, "This draft does not exist.");
        }
        draft.setName(body.name());
        draft.setDocument(body.document());
        draft.setUpdatedAt(Instant.now());
        drafts.save(draft);
        return ResponseEntity.ok(Map.of("updatedAt", draft.getUpdatedAt().toString()));
    }

    @DeleteMapping("/{id}")
    @Transactional
    public Map<String, Boolean> delete(@AuthenticationPrincipal User user, @PathVariable UUID id) {
        drafts.findByIdAndOwner(id, user.getUsername()).ifPresent(drafts::delete);
        return Map.of("deleted", true);
    }

    private static ResponseEntity<Map<String, String>> refuse(HttpStatus status, String why) {
        return ResponseEntity.status(status).body(Map.of("error", why));
    }
}

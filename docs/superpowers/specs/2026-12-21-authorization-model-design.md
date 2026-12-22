# Authorization model and standalone authorization module — design

Date: 2026-12-21
Status: approved 2026-12-21

## 1. Intent

Orka authenticates users (JWT) but does not authorize them. Role records exist on
workflow definitions, task definitions, workflow runs and task runs, but no permission
is attached to any role, and the few checks that exist were bypassed during
development (`if(false)`, `isAuthorized = true`, `findAll()` listings).

This work defines an explicit authorization model and implements it as a
self-contained module inside `common-grammar`, then turns enforcement on in every
service that owns a protected resource. Once it is correct, the same interface will be
served by the AuthorizationManager service (a later, separate piece of work) without
callers changing.

## 2. Goals, non-goals, anti-goals

Goals
- One question answers every check: `can(username, action, resource)`. Default deny.
- All role semantics live in one policy class. No caller inspects role lists.
- Every bypassed check is restored and every listing returns only what the user may see.
- The acting username always comes from the authenticated principal.
- Role values round-trip correctly between proto and entity.
- Tests cover owner, authorized user, unauthorized user, missing resource and
  cross-user access for every enforcement point.

Non-goals (this round)
- Groups/teams, a super-admin role.
- APIs to add or remove grants after a definition or run is created.
- Caching of grants (the in-memory `Store` in AuthorizationManager stays untouched).
- Authenticating gRPC callers (internal ports remain trusted; network restriction is
  still required, as the README says).
- Changing how role enums are stored in the database (see §8).
- Other non-auth bugs/TODOs (script timeout, Automata traversal, etc.) — next piece.

Anti-goals (would be a failure even if it compiles)
- A user can see or act on a resource through a path the matrix in §5 does not grant.
- Listing and single-item checks disagree about what a user can see.
- A request body can choose whose identity the action runs as.
- Auth rules duplicated in repositories, services and NotificationManager separately.

## 3. Constraints

- Java 24, Spring Boot 4.1, Spring Data JPA, shared PostgreSQL schema,
  `ddl-auto: update`, no migration tool.
- `common-grammar` is a library already carrying Spring beans (`@Service`
  `AuthAnsweringService`) and repositories; consumers are RunManager,
  DefinitionManager, NotificationManager (and later AuthorizationManager).
- Proto files in `common-grammar/src/main/proto` are the API contract; generated code is
  never edited.
- `TaskRunAuthorization.authRole` and `WorkflowRunAuthorization.authRole` are stored as
  ordinals (no `@Enumerated(STRING)`); definition-level roles are stored as strings.

## 4. Approaches

- **A. In-process module in `common-grammar` (chosen).** An `AuthorizationService`
  interface with a JPA-backed implementation evaluated against the shared database.
  Consumers inject it. AuthorizationManager later provides a gRPC-backed implementation
  of the same interface. Chosen because it gets correct enforcement live now with no new
  network hop or deployment change, and matches the README's "local modular auth
  provisioning service which will be swapped out".
- **B. AuthorizationManager as a gRPC service from day one.** Rejected for now: adds a
  network dependency, failure mode and deployment change before the rules themselves are
  proven.

## 5. The model

### Resources
`WORKFLOW_DEFINITION`, `TASK_DEFINITION`, `WORKFLOW_RUN`, `TASK_RUN`, identified by UUID.

### Actions
| Action | Applies to | Meaning |
|---|---|---|
| `VIEW` | all four | Read the resource |
| `START_RUN` | WORKFLOW_DEFINITION | Start a run of it (and grant access on that run) |
| `PROVIDE_INPUT` | TASK_RUN | Provide input to its current state |
| `MANAGE_ACCESS` | WORKFLOW_DEFINITION, WORKFLOW_RUN | Change grants (no API yet; defined so the future API has a rule) |

### Role → permission matrix (direct grants)
| Grant held | VIEW | START_RUN | PROVIDE_INPUT | MANAGE_ACCESS |
|---|---|---|---|---|
| WorkflowDefinition MANAGER | definition | ✓ | – | definition |
| WorkflowDefinition CONFIGURATOR | definition | ✓ | – | – |
| WorkflowDefinition VIEWER | definition | – | – | – |
| TaskDefinition MANAGER / CONFIGURATOR / VIEWER | task definition | – | – | – |
| TaskDefinition CANDIDATE_ASSIGNEE | task definition + task runs of it | – | task runs of it | – |
| WorkflowRun MANAGER | run + all its task runs | – | all its task runs | run |
| WorkflowRun CONFIGURATOR | run + all its task runs | – | – | – |
| TaskRun ASSIGNEE | that task run | – | that task run | – |
| TaskRun VIEWER | that task run | – | – | – |

### Inheritance (downward only, nothing upward)
1. WorkflowDefinition **MANAGER** can VIEW every run of the definition and every task run
   in those runs. CONFIGURATOR and VIEWER do **not** see runs they were not granted on
   (decided: Alice-the-viewer must not see Bob's run).
2. VIEW on a WorkflowRun implies VIEW on all its task runs.
3. A TaskDefinition grant implies VIEW on its parent WorkflowDefinition (read-only), so
   candidate assignees can see what they are a candidate for. *(Builder's call, made here.)*
4. A TaskRun grant does **not** imply VIEW on the parent WorkflowRun.
5. Any WorkflowDefinition grant implies VIEW on that definition's task definitions
   (a definition is one document; its tasks are part of it). *(Builder's call, made here.)*

### Implicit and automatic grants
- `WorkflowDefinition.creatorName` is an **implicit WorkflowDefinition MANAGER**, always,
  with no grant row (decided; covers existing data without a backfill). `RolePolicy`
  evaluation, `usersWith` and listings all include this creator branch. The creator name is
  the principal, not request data.
- Starting a run grants the starter WorkflowRun MANAGER (a real grant row).

### What a response may contain (decided)
Anyone who can VIEW a definition or run gets the full definition/run (all tasks / task
runs it includes), but the **grant lists** (`authorizations` fields) are populated only for
callers who have MANAGE_ACCESS on that definition or run; everyone else gets them empty.
Task-run DTOs follow their run: grant lists only for MANAGE_ACCESS on the parent run.

### Granting at run start
Anyone with START_RUN on the definition may, in the start request, grant any
WorkflowRun or TaskRun role on the new run to any user (agreed in conversation:
"only someone who can start a run may hand out access to it"). No separate
MANAGE_ACCESS check on the definition.

### Validation on create / start
- Any role equal to `*_UNSPECIFIED` or not mappable → request rejected (400).
- Start-run task grants naming a task that is not in the definition → 400
  (resolves the `WorkflowRunAssembler` TODO; today it NPEs).
- Blank usernames in grants → 400.

### Error semantics *(builder's call, made here)*
- Resource does not exist → 404.
- Resource exists but the user cannot VIEW it → 404 (do not reveal existence).
- User can VIEW but lacks the requested action → 403.

## 6. Module design (`common-grammar`, package `com.Orka.authorization`)

- `Action`, `ResourceType` enums; `ResourceRef(ResourceType type, UUID id)` record.
- `RolePolicy` — pure, no Spring, no DB. Static tables from §5: given a grant (resource
  level + role) answers which actions it gives on which resource levels. Fully unit-tested
  against the matrix.
- `AuthorizationService` interface:
  - `boolean can(String username, Action action, ResourceRef resource)`
  - `void require(String username, Action action, ResourceRef resource)` → throws
    `AuthorizationException` carrying 403 or 404 per §5.
  - `Set<String> usersWith(Action action, ResourceRef resource)` — for notifications.
  - `<T> List<T> filterVisible(String username, ResourceType type, List<T> items, Function<T,UUID> id)`
    or equivalent, so listings use the same rule as single checks.
- `JpaAuthorizationService` (`@Service`, `@Transactional(readOnly = true)`) — loads the
  grant chain for the resource (task run → its run → its definition, task definition)
  with targeted queries and evaluates each grant via `RolePolicy`.
- `AuthRoleMapper` — explicit switch-based mapping proto ↔ entity for all four role
  enums, replacing the name-based `ProtoEnumMapper` for roles (name-based mapping cannot
  work: entity `ASSIGNEE` vs proto `TASK_RUN_ASSIGNEE`; this currently throws inside
  `TaskRunService.toTaskRunAuthDTO`).
- Delete `common-grammar/.../service/AuthAnsweringService.java`; its callers move to
  `AuthorizationService`. AuthorizationManager's own copy is left as-is (next piece).

Listings: services may keep using the existing `findAuthorized*` repository queries as a
cheap pre-filter, but must pass results through `filterVisible` so the policy is the single
source of truth. *(Builder's call.)*

## 7. Enforcement points

| Service / method | Check | Notes |
|---|---|---|
| RestService — all controllers | username/creatorName overwritten from principal | Remove "username must match" 400/401 checks; just overwrite |
| DefinitionManager `createWorkflowDefinition` | authenticated; validation §5 | creatorName = principal (implicit MANAGER) |
| DefinitionManager `getAllWorkflowDefinitions` | VIEW filter | Include task-definition-grant holders (§5 rule 3); fix commented-out role mapping |
| RunManager `startWorkflowRun` | START_RUN on definition | Auto-grant starter; validation; return an error response instead of NPE when definition missing / denied |
| RunManager `provideInput` | PROVIDE_INPUT on task run | Fix: check uses task-run id. Publish `task-input-provided` only on success (today it always publishes) |
| RunManager `getAllTaskRuns` | VIEW filter | Replace `findAll()` |
| RunManager `getAllWorkflowRuns` | VIEW filter | Replace `findAll()`; fix commented-out role mapping |
| RunManager `getTaskRunById` | VIEW on task run | Remove `isAuthorized = true` |
| RunManager `getWorkflowRunById` | VIEW on run | Nested task runs included (rule 2) |
| NotificationManager `RecipientResolver` | recipients = `usersWith(VIEW, resource)`; `userCanPublish` = `can(VIEW)` | STATE_RUN maps to its task run; USER scope unchanged. VIEW-to-publish keeps today's behaviour *(builder's call; a stronger `NOTIFY` action can be added later)* |

## 8. Contract and data changes

- `common.proto`: add `TASK_DEFINITION_CANDIDATE_ASSIGNEE = 4` to `TaskDefinitionAuthRole`.
- Start-run response needs a status code; if `StartWorkflowRunResponse` lacks a
  `ProtoHttpResponse`, add one (new field number, backward compatible).
- Role storage stays as is. Ordinal-stored enums (`TASK_RUN_AUTH_ROLE`,
  `WORKFLOW_RUN_AUTH_ROLE`) must only ever gain values at the end; add a one-line comment
  on each. Switching to STRING storage needs a manual data migration and is deferred.

## 9. Testing

- `RolePolicyTest`: every cell of the §5 matrix and every inheritance rule, plus
  `UNSPECIFIED`/null → deny.
- `JpaAuthorizationService` tests against a real database slice (`@DataJpaTest` with an
  embedded DB in test scope, or Testcontainers PostgreSQL if available): owner,
  authorized, unauthorized, missing resource, cross-user, and Alice/Bob (definition
  VIEWER cannot see another user's run).
- Service tests in RunManager and DefinitionManager for each row of §7, including
  "input event is not published on denial".
- `AuthRoleMapperTest`: every value both directions; UNSPECIFIED rejected.

## 10. Later migration to AuthorizationManager

AuthorizationManager will implement `AuthorizationService` over gRPC (or serve it and
have a client implementation in `common-grammar`). Because consumers depend only on the
interface and `RolePolicy` is pure, the move is: new proto service, server in
AuthorizationManager reusing `RolePolicy`, client implementation selected by
configuration. Not part of this design.

Done on 2026-12-22: `RemoteAuthorizationService` is the client, and `ORKA_AUTHORIZATION_MANAGER` selects it.
The default is still the in-process model.

## 11. Left to the builder

- Exact query shapes in `JpaAuthorizationService` and whether to batch for listings.
- Name and shape of the exception-to-response translation in each service.
- Test database choice (embedded vs Testcontainers) based on what builds offline.

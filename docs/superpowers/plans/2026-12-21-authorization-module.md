# Authorization Module Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement the approved authorization model as a module in `common-grammar` and enforce it in RestService, DefinitionManager, RunManager and NotificationManager.

**Architecture:** A pure `RolePolicy` maps held roles (tagged by their relation to the target resource) to allowed actions. `JpaAuthorizationService` collects each user's roles by walking the entity graph from the target (task run → run → definition, task definition, creator) and asks `RolePolicy`. Services depend only on the `AuthorizationService` interface, so AuthorizationManager can later supply a remote implementation.

**Tech Stack:** Java 24, Spring Boot 4.1, Spring Data JPA, protobuf/gRPC, JUnit 5 + Mockito + AssertJ (`spring-boot-starter-test`).

**Spec:** `docs/superpowers/specs/2026-12-21-authorization-model-design.md`

## Global Constraints

- Build with the cached Maven: `MVN=/c/Users/goran/.m2/wrapper/dists/apache-maven-3.9.16-bin/5grr65jo27hi51sujmtcldfovl/apache-maven-3.9.16/bin/mvn`, always `-o` (offline). `mvnw.cmd` does not work in this shell. Do not use `clean` on `common-grammar` (protoc temp dir is locked by the IDE).
- Default deny. Unknown/null/`*_UNSPECIFIED` roles grant nothing.
- `WorkflowDefinition.creatorName` is an implicit WorkflowDefinition MANAGER (no grant row).
- Response semantics: missing resource → 404; exists but no VIEW → 404; VIEW but lacks action → 403.
- Grant lists (`authorizations` fields) in responses populated only when caller has MANAGE_ACCESS on that definition / run (task runs: on their parent run); otherwise empty.
- Ordinal-stored enums (`TASK_RUN_AUTH_ROLE`, `WORKFLOW_RUN_AUTH_ROLE`) may only gain values at the end; do not reorder.
- Never edit generated sources. Proto changes: new fields/values only, new numbers.
- Usernames match exactly (case-sensitive); blank username → deny.
- No commits unless the user asks; each task ends with its module tests green.

## Review Focus

1. Legacy grant rows with `null` role (written before mappers were fixed) → ignored by policy, mapped to `*_UNSPECIFIED` in DTOs, never NPE. Test in Task 3 and Task 5.
2. Broken graph links (task run with null `workflowRun`/`taskDefinition`, run with null definition) → treated as "no roles via that link", not NPE. Test in Task 3.
3. Malformed UUID strings in request ids → 404-style response (or INVALID_ARGUMENT for create), never 500/NPE. Test in Tasks 5 and 6.
4. Start-run request listing the starter again, or the same user twice → one effective grant each; starter always WorkflowRun MANAGER. Test in Task 6.
5. Denied `provideInput` must not publish `task-input-provided` and must not mutate state input. Test in Task 5.

---

### Task 1: Role contract and explicit role mapping

**Files:**
- Modify: `common-grammar/src/main/proto/common.proto` (add `TASK_DEFINITION_CANDIDATE_ASSIGNEE = 4;` to `TaskDefinitionAuthRole`)
- Modify: `common-grammar/pom.xml` (add `spring-boot-starter-test`, scope `test`)
- Modify: `common-grammar/src/main/java/com/Orka/ENUM/AuthEnums/TASK_RUN_AUTH_ROLE.java`, `WORKFLOW_RUN_AUTH_ROLE.java` (one-line "ordinal-stored: append only" comment)
- Create: `common-grammar/src/main/java/com/Orka/authorization/AuthRoleMapper.java`
- Test: `common-grammar/src/test/java/com/Orka/authorization/AuthRoleMapperTest.java`

**Interfaces — Produces:**
- `AuthRoleMapper.toEntity(WorkflowDefinitionAuthRole) : WORKFLOW_DEFINITION_AUTH_ROLE` (and the three other pairs: `TaskDefinitionAuthRole↔TASK_DEFINITION_AUTH_ROLE`, `WorkflowRunAuthRole↔WORKFLOW_RUN_AUTH_ROLE`, `TaskRunAuthRole↔TASK_RUN_AUTH_ROLE`). `UNSPECIFIED`/`UNRECOGNIZED`/null → throws `IllegalArgumentException("Invalid role: <value>")`.
- `AuthRoleMapper.toProto(<entity enum>) : <proto enum>`; null → `*_UNSPECIFIED`.

- [ ] Step 1: Write `AuthRoleMapperTest`: for every entity value of each enum, `toEntity(toProto(v)) == v`; `toProto(null)` returns the `_UNSPECIFIED` constant; `toEntity(X_UNSPECIFIED)` and `toEntity(null)` throw `IllegalArgumentException`; `toEntity(TaskDefinitionAuthRole.TASK_DEFINITION_CANDIDATE_ASSIGNEE) == CANDIDATE_ASSIGNEE`; `toProto(WORKFLOW_RUN_AUTH_ROLE.MANAGER) == WORKFLOW_RUN_MANAGER` (ordinals differ, names differ).
- [ ] Step 2: Run `"$MVN" -o -pl common-grammar test -Dtest=AuthRoleMapperTest` → FAIL (class missing).
- [ ] Step 3: Proto value, pom dependency, enum comments, `AuthRoleMapper` with exhaustive `switch` expressions.
- [ ] Step 4: Re-run → PASS. Then `"$MVN" -o -pl common-grammar install -DskipTests` → BUILD SUCCESS.

### Task 2: Model types and RolePolicy

**Files:**
- Create in `common-grammar/src/main/java/com/Orka/authorization/`: `Action.java`, `ResourceType.java`, `ResourceRef.java`, `Role.java`, `Relation.java`, `HeldRole.java`, `RolePolicy.java`
- Test: `common-grammar/src/test/java/com/Orka/authorization/RolePolicyTest.java`

**Interfaces — Produces:**
- `enum Action { VIEW, START_RUN, PROVIDE_INPUT, MANAGE_ACCESS }`
- `enum ResourceType { WORKFLOW_DEFINITION, TASK_DEFINITION, WORKFLOW_RUN, TASK_RUN }`
- `record ResourceRef(ResourceType type, UUID id)` with static factories `workflowDefinition(UUID)`, `taskDefinition(UUID)`, `workflowRun(UUID)`, `taskRun(UUID)`.
- `enum Role { WD_MANAGER, WD_CONFIGURATOR, WD_VIEWER, TD_MANAGER, TD_CONFIGURATOR, TD_VIEWER, TD_CANDIDATE_ASSIGNEE, WR_MANAGER, WR_CONFIGURATOR, TR_ASSIGNEE, TR_VIEWER }` with static `of(<each entity enum>)` returning `Optional<Role>` (null → empty).
- `enum Relation { SELF, DEFINITION, RUN, TASK_DEFINITION, CHILD_TASK_DEFINITION }`
- `record HeldRole(Relation relation, Role role)`
- `final class RolePolicy { static Set<Action> actions(ResourceType target, Collection<HeldRole> held) }`

Policy table (target, relation, role → actions); anything not listed grants nothing:

| Target | Relation | Role | Actions |
|---|---|---|---|
| WORKFLOW_DEFINITION | SELF | WD_MANAGER | VIEW, START_RUN, MANAGE_ACCESS |
| WORKFLOW_DEFINITION | SELF | WD_CONFIGURATOR | VIEW, START_RUN |
| WORKFLOW_DEFINITION | SELF | WD_VIEWER | VIEW |
| WORKFLOW_DEFINITION | CHILD_TASK_DEFINITION | any TD_* | VIEW |
| TASK_DEFINITION | SELF | any TD_* | VIEW |
| TASK_DEFINITION | DEFINITION | any WD_* | VIEW |
| WORKFLOW_RUN | SELF | WR_MANAGER | VIEW, MANAGE_ACCESS |
| WORKFLOW_RUN | SELF | WR_CONFIGURATOR | VIEW |
| WORKFLOW_RUN | DEFINITION | WD_MANAGER | VIEW |
| TASK_RUN | SELF | TR_ASSIGNEE | VIEW, PROVIDE_INPUT |
| TASK_RUN | SELF | TR_VIEWER | VIEW |
| TASK_RUN | RUN | WR_MANAGER | VIEW, PROVIDE_INPUT |
| TASK_RUN | RUN | WR_CONFIGURATOR | VIEW |
| TASK_RUN | TASK_DEFINITION | TD_CANDIDATE_ASSIGNEE | VIEW, PROVIDE_INPUT |
| TASK_RUN | DEFINITION | WD_MANAGER | VIEW |

- [ ] Step 1: `RolePolicyTest` — a parameterized test over every row above asserting exact action sets; plus: empty held → empty; `WD_VIEWER` and `WD_CONFIGURATOR` at DEFINITION on WORKFLOW_RUN and TASK_RUN → empty (Alice/Bob); `TR_ASSIGNEE` at SELF on TASK_RUN does not appear for WORKFLOW_RUN target; `TD_VIEWER` at TASK_DEFINITION on TASK_RUN → empty; multiple roles union.
- [ ] Step 2: Run `-Dtest=RolePolicyTest` → FAIL.
- [ ] Step 3: Implement types; `RolePolicy` holds the table as an immutable `Map<ResourceType, Map<Relation, Map<Role, Set<Action>>>>`.
- [ ] Step 4: Run → PASS.

### Task 3: AuthorizationService and JPA implementation

**Files:**
- Create in `common-grammar/src/main/java/com/Orka/authorization/`: `AuthorizationService.java`, `AuthorizationException.java`, `HeldRoleCollector.java`, `JpaAuthorizationService.java`
- Test: `common-grammar/src/test/java/com/Orka/authorization/JpaAuthorizationServiceTest.java`

**Interfaces — Consumes:** Task 2 types. Repositories: `WorkflowDefinitionRepository`, `TaskDefinitionRepository`, `WorkflowRunRepository`, `TaskRunRepository`.

**Interfaces — Produces:**
```java
public interface AuthorizationService {
    Set<Action> actions(String username, ResourceRef resource);          // empty if missing/blank user
    boolean can(String username, Action action, ResourceRef resource);
    void require(String username, Action action, ResourceRef resource);  // throws AuthorizationException
    Set<String> usersWith(Action action, ResourceRef resource);
    <T> List<T> filterVisible(String username, ResourceType type, List<T> items, Function<T, UUID> idOf);
}
public class AuthorizationException extends RuntimeException {
    public enum Reason { NOT_FOUND, FORBIDDEN }
    public Reason reason(); public int statusCode(); // 404 / 403
}
@Component class HeldRoleCollector {
    Optional<Map<String, List<HeldRole>>> rolesByUser(ResourceRef resource); // empty Optional = resource missing
}
```
`require`: resource missing → NOT_FOUND; no VIEW → NOT_FOUND; VIEW but not `action` → FORBIDDEN. `JpaAuthorizationService` is `@Service @Transactional(readOnly = true)`.

Collector walk (null links skipped; null/unmappable roles skipped; blank usernames skipped):
- WORKFLOW_DEFINITION: own grants → SELF; creator → SELF WD_MANAGER; each task's grants → CHILD_TASK_DEFINITION.
- TASK_DEFINITION: own grants → SELF; parent definition grants + creator → DEFINITION.
- WORKFLOW_RUN: own grants → SELF; its definition grants + creator → DEFINITION.
- TASK_RUN: own grants → SELF; run grants → RUN; task definition grants → TASK_DEFINITION; run's definition grants + creator → DEFINITION.

- [ ] Step 1: Tests with mocked repositories returning in-memory entity graphs (fixture: definition "approval" created by `owner`, VIEWER `alice`, task def with CANDIDATE_ASSIGNEE `carol`, run started by `bob` with WR_MANAGER `bob`, task run with TR_VIEWER `dave`):
  - `owner` (creator only, no row): can VIEW/START_RUN/MANAGE_ACCESS definition; VIEW run and task run; not PROVIDE_INPUT.
  - `alice`: VIEW definition; `can(VIEW, run) == false`; `require(alice, VIEW, run)` throws NOT_FOUND.
  - `bob`: PROVIDE_INPUT task run; `require(bob, START_RUN, definition)` throws NOT_FOUND (no definition view).
  - `carol`: VIEW + PROVIDE_INPUT task run; VIEW definition (rule 3); not VIEW run.
  - `dave`: VIEW task run; `require(dave, PROVIDE_INPUT, taskRun)` throws FORBIDDEN.
  - `mallory` (no roles) → empty actions everywhere; unknown id → `require` NOT_FOUND; blank username → empty.
  - Legacy grant with null role and task run with null `workflowRun` → no exception, those links grant nothing.
  - `usersWith(VIEW, taskRun) == {owner, bob, carol, dave}`; `usersWith(VIEW, run) == {owner, bob}`.
  - `filterVisible(alice, WORKFLOW_RUN, [run], WorkflowRun::getId)` is empty; for `bob` returns `[run]`.
- [ ] Step 2: Run `-Dtest=JpaAuthorizationServiceTest` → FAIL.
- [ ] Step 3: Implement.
- [ ] Step 4: Run all `common-grammar` tests → PASS; `install -DskipTests`.

### Task 4: RestService derives identity from the principal

**Files:**
- Modify: `RestService/src/main/java/com/Orka/controller/RestBlueprintController/RestDefinitionController.java`
- Modify: `RestService/src/main/java/com/Orka/controller/RestRunController/RestRunController.java`
- Test: `RestService/src/test/java/com/Orka/controller/IdentityOverwriteTest.java`

Behaviour: every request forwarded to a manager is rebuilt with `username` (and for create, `creator_name`) set to the principal's username; the "must match" 400/401 checks are removed. A `StatusRuntimeException` from a client with `INVALID_ARGUMENT` → 400, `NOT_FOUND` → 404, `PERMISSION_DENIED` → 403 (small private helper per controller). Responses carrying `ProtoHttpResponse` use its status code.

- [ ] Step 1: Tests (controllers instantiated directly with mocked clients, `SecurityContextHolder` set to principal `alice`): create with body username `mallory` / creatorName `mallory` → client receives `alice` / `alice`; startWorkflow with body username `mallory` → client receives `alice`; provideInput with body username `mallory` → client receives `alice` (no 401); create when client throws `INVALID_ARGUMENT` → 400.
- [ ] Step 2: Run `"$MVN" -o -pl RestService test -Dtest=IdentityOverwriteTest` → FAIL.
- [ ] Step 3: Implement.
- [ ] Step 4: Run → PASS.

### Task 5: RunManager — task runs

**Files:**
- Modify: `RunManager/pom.xml` (add `spring-boot-starter-test`, test scope)
- Modify: `RunManager/src/main/java/com/Orka/service/TaskRunService.java`
- Create: `common-grammar/src/main/java/com/Orka/authorization/AuthorizationDtoMapper.java` (grant-list DTO mapping via `AuthRoleMapper`, shared by Tasks 6 and 7)
- Modify: `common-grammar/src/main/java/com/Orka/repository/TaskRunRepository.java` (`findAuthorizedTaskRuns`: add `OR wd.creatorName = :username`)
- Test: `RunManager/src/test/java/com/Orka/service/TaskRunServiceTest.java`

**Interfaces — Produces:**
- `TaskRunService.getTaskRunById(String id, String username) : GetSingleTaskRunResponse` (unchanged signature)
- `TaskRunService.toTaskRunDTO(TaskRun, String username) : TaskRunDTO` (package-private; grants only if `can(username, MANAGE_ACCESS, workflowRun(parent))`)
- `AuthorizationDtoMapper.taskRunGrants(TaskRun) : List<TaskRunAuthorization>`, `workflowRunGrants(WorkflowRun) : List<WorkflowRunAuthorization>`, `workflowDefinitionGrants(WorkflowDefinition) : List<WorkflowDefinitionAuthorization>`; null role → `_UNSPECIFIED`.

Behaviour: replace `AuthAnsweringService` with `AuthorizationService`. `_provideInput`: malformed id → 404; `require(username, PROVIDE_INPUT, taskRun(id))`, map `AuthorizationException` to its status code. `provideInput` publishes the event only when `response.getDone()`. `getAllTaskRuns`: `filterVisible` over `findAuthorizedTaskRuns(username)` (a superset of visible task runs once the creator clause is added). `getTaskRunById`: `require(VIEW)`; malformed id → 404. Remove `isAuthorized = true` and the `if(false)`.

- [ ] Step 1: Tests (mocks for repositories, publisher, `AuthorizationService`): denied provideInput → status 403, publisher never called, `stateRunRepository.save` never called; allowed → 200 and publisher called once; malformed task run id → 404 and no publish; getTaskRunById for user without VIEW → 404; getAllTaskRuns returns only items `filterVisible` keeps; task run DTO for a viewer without MANAGE_ACCESS has empty `authorizationsList`, for a run MANAGER has grants with correct roles; grant row with null role maps to `TASK_RUN_UNSPECIFIED`.
- [ ] Step 2: Run `"$MVN" -o -pl RunManager test -Dtest=TaskRunServiceTest` → FAIL.
- [ ] Step 3: Implement.
- [ ] Step 4: Run → PASS.

### Task 6: RunManager — workflow runs and start-run

**Files:**
- Modify: `common-grammar/src/main/proto/workflow_run.proto` (`StartWorkflowRunResponse`: add `ProtoHttpResponse http_response = 3;` and import)
- Modify: `RunManager/src/main/java/com/Orka/service/WorkflowRunService.java`
- Modify: `RunManager/src/main/java/com/Orka/Assembler/WorkflowRunAssembler/WorkflowRunAssembler.java`
- Modify: `RunManager/src/main/java/com/Orka/grpc/RunManagerServiceImpl.java`
- Delete: `common-grammar/src/main/java/com/Orka/service/AuthAnsweringService.java`
- Test: `RunManager/src/test/java/com/Orka/service/WorkflowRunServiceTest.java`, `RunManager/src/test/java/com/Orka/Assembler/WorkflowRunAssemblerTest.java`

**Interfaces — Produces:** `WorkflowRunService.startWorkflowRun(StartWorkflowRunRequest) : StartWorkflowRunResponse` (now returns the response, with `http_response` set; on success also publishes `workflow-created` — move publishing from `RunManagerServiceImpl` into the service after save).

Behaviour: malformed definition id → 404; `require(username, START_RUN, workflowDefinition(id))`; assembler validates grants: unknown task name, blank username or unmappable role → `IllegalArgumentException` → 400; starter added as `WR_MANAGER`, grants deduplicated by (username, role). `getAllWorkflowRuns`: candidates from `WorkflowRunRepository`'s existing authorized query with `OR wd.creatorName = :username` added (modify `common-grammar/.../repository/WorkflowRunRepository.java`), filtered with `filterVisible`. `getWorkflowRunById`: `require(VIEW)`; grants only with MANAGE_ACCESS. Replace the commented-out role mapping with `AuthorizationDtoMapper`. `RunManagerServiceImpl.getAllWorkflowRuns` must not call `onNext` after `onError`.

- [ ] Step 1: Tests: start by user without START_RUN → 404 (or 403 when they can VIEW); start with unknown task name in grants → 400 and nothing saved; successful start → run saved with starter `WR_MANAGER` exactly once even if the request also lists the starter, publisher called once, response `http_response.status_code == 200` and id set; missing definition → 404, no NPE; getWorkflowRunById for definition VIEWER (`alice`) → 404; run DTO grants empty for run CONFIGURATOR, populated for run MANAGER.
- [ ] Step 2: Run `"$MVN" -o -pl common-grammar install -DskipTests` then `"$MVN" -o -pl RunManager test` → FAIL.
- [ ] Step 3: Implement; update `RestRunController.startWorkflow` to use `http_response.status_code` when set.
- [ ] Step 4: Run RunManager and RestService tests → PASS.

### Task 7: DefinitionManager

**Files:**
- Modify: `DefinitionManager/src/main/java/com/Orka/service/DefinitionManagerService.java`
- Modify: `DefinitionManager/src/main/java/com/Orka/assembler/WorkflowDefinitionAssembler.java`, `TaskDefinitionAssembler.java` (use `AuthRoleMapper`; drop local `*_ENUM_MAPPER`)
- Modify: `common-grammar/src/main/java/com/Orka/repository/WorkflowDefinitionRepository.java` (add `findVisibleCandidates(username)`: DISTINCT definitions where creator = username OR a definition grant OR a task-definition grant for username)
- Modify: `DefinitionManager/src/main/java/com/Orka/grpc/DefinitionMangerController.java` (map `IllegalArgumentException` → `INVALID_ARGUMENT`; remove resolved TODO)
- Test: extend `DefinitionManager/src/test/java/com/Orka/service/DefinitionManagerServiceTest.java` and existing assembler tests

Behaviour: creator name = `request.getUsername()` (set by RestService); `UNSPECIFIED` roles or blank grant usernames → `INVALID_ARGUMENT`. `getAllWorkflowDefinitions`: `filterVisible(findVisibleCandidates(username))`; grant lists only with MANAGE_ACCESS; DTO roles via `AuthorizationDtoMapper.workflowDefinitionGrants`.

- [ ] Step 1: Tests: create with a `WORKFLOW_UNSPECIFIED` grant → `onError` with `INVALID_ARGUMENT`, nothing saved; created definition's `creatorName` equals request username, not `creator_name`; listing for candidate assignee includes the definition with empty grant list; listing for creator includes grants with correct proto roles; existing assembler tests updated for `AuthRoleMapper` and still pass.
- [ ] Step 2: Run `"$MVN" -o -pl DefinitionManager test` → FAIL.
- [ ] Step 3: Implement.
- [ ] Step 4: Run → all DefinitionManager tests PASS (43 existing + new).

### Task 8: NotificationManager recipients

**Files:**
- Modify: `NotificationManager/src/main/java/com/Orka/notification/service/RecipientResolver.java`
- Test: `NotificationManager/src/test/java/com/Orka/notification/service/RecipientResolverTest.java`

Behaviour: `resolve` = `authorizationService.usersWith(VIEW, ref)` (STATE_RUN → its task run's ref; missing → empty set; USER unchanged). `userCanPublish` = `can(username, VIEW, ref)` (USER unchanged). Repositories other than `StateRunRepository` and `UserRepository` are no longer needed.

- [ ] Step 1: Tests with mocked `AuthorizationService`: WORKFLOW_RUN resolve returns exactly `usersWith` result; STATE_RUN maps to task run; unknown state run → empty; USER scope unchanged; `userCanPublish` delegates to `can`.
- [ ] Step 2: Run → FAIL. Step 3: implement. Step 4: run → PASS.

### Task 9: Docs and full verification

**Files:** `README.md` (Authorization section: model summary + link to spec; remove fixed items from Known limitations), `docs/superpowers/specs/...` unchanged.

- [ ] Step 1: Update README.
- [ ] Step 2: `"$MVN" -o install -Dmaven.test.skip=true` then `"$MVN" -o test -pl common-grammar,DefinitionManager,RunManager,RestService,NotificationManager` → BUILD SUCCESS, zero failures.
- [ ] Step 3: Grep confirms no `if(false)`, `isAuthorized = true`, or `AuthAnsweringService` references outside AuthorizationManager.

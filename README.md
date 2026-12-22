# Orka

Orka runs workflows in which people and scripts take turns. You draw a workflow in the browser: who is asked what, which scripts run, and what leads to what. Orka then moves every run along, asks people by email when it is their turn, runs the scripts in containers, and shows how each run went.

![A workflow with all its runs](docs/images/workflow.png)

To try it, start PostgreSQL and Docker Desktop, run `.\start.cmd` and open http://localhost:8080.

| | |
| --- | --- |
| ![The builder](docs/images/builder.png) | ![A run on its drawing](docs/images/run.png) |

The backend is a Maven multi-module project with Java 24, Spring Boot 4.1, gRPC, Kafka, PostgreSQL and Protobuf. The web application in `frontend/` uses React and TypeScript.

## Current status

Orka works end to end on one computer or one Docker host. Read [Known limitations](#known-limitations) before putting it on a server.

## Contents

- [Architecture](#architecture)
- [Repository layout](#repository-layout)
- [Requirements](#requirements)
- [Run with Docker Compose](#run-with-docker-compose)
- [Web application](#web-application)
- [Run services locally](#run-services-locally)
- [REST API](#rest-api)
- [gRPC API](#grpc-api)
- [Workflow model](#workflow-model)
- [Event-driven execution](#event-driven-execution)
- [Configuration](#configuration)
- [Persistence](#persistence)
- [Testing](#testing)
- [Development guidelines](#development-guidelines)
- [Known limitations](#known-limitations)
- [Troubleshooting](#troubleshooting)

## Architecture

```mermaid
flowchart LR
    Client[HTTP client] --> REST[RestService :4536]
    REST --> DM[DefinitionManager gRPC :9090]
    REST --> RM[RunManager gRPC :7070]
    DM --> DB[(PostgreSQL)]
    RM --> DB
    DM --> Kafka[(Kafka :9092)]
    RM --> Kafka
    AUTO[Automata] --> DB
    AUTO --> Kafka
    EXEC[ScriptExecutor] --> DB
    EXEC --> Kafka
    NOTIFY[NotificationManager :4646] --> DB
    NOTIFY --> Kafka
    Kafka --> AUTO
    Kafka --> EXEC
    Kafka --> NOTIFY
    Client --> NOTIFY
```

### Service responsibilities

| Module | Responsibility | Interface or process | Default address |
| --- | --- | --- | --- |
| `common-grammar` | Shared JPA entities, repositories, utilities, Protobuf sources, and generated Java contracts | Library dependency | Not a service |
| `DefinitionManager` | Persists workflow definitions and serves DefinitionManager gRPC operations | Spring Boot and gRPC | `localhost:9090` |
| `RunManager` | Starts, cancels, retries and lists runs, and starts scheduled ones | Spring Boot and gRPC | `localhost:7070` |
| `RestService` | Authenticated HTTP facade; calls DefinitionManager and RunManager | Spring Boot HTTP | `http://localhost:4536` |
| `Automata` | Advances the workflow state machine, ends runs that cannot go on, and catches up with lost messages | Kafka consumer/producer | No HTTP port configured |
| `ScriptExecutor` | Runs scripts in Docker containers, stores what they print while they run, and picks up scripts that were interrupted | Kafka consumer/producer | No HTTP port is intended |
| `NotificationManager` | Consumes workflow events, resolves authorized recipients, broadcasts websocket notifications, keeps each person's notifications, and emails people about their tasks | Spring Boot HTTP/WebSocket and Kafka consumer | `http://localhost:4646` |
| `AuthorizationManager` | Optional. Answers permission questions for the others, from the same model | Spring Boot and gRPC | `localhost:6060` |

The root project is an aggregator with `pom` packaging. The root `src` directory is not a service module and should not be used as the application entry point.

## Repository layout

```text
.
├── pom.xml                    Maven reactor
├── docker-compose.yaml        Development infrastructure and service orchestration
├── common-grammar/            Shared domain model and .proto contracts
├── DefinitionManager/         Workflow-definition gRPC service
├── RunManager/                Workflow-run gRPC service
├── RestService/               HTTP API and JWT security
├── Automata/                  Workflow state-machine worker
├── ScriptExecutor/            Docker script-execution worker
├── NotificationManager/       WebSocket notifications, stored notifications and task emails
├── AuthorizationManager/      Optional gRPC service for permission questions
├── frontend/                  Web application (React)
└── src/                       Root Spring starter skeleton, not a reactor module
```

Generated files under `target/` are build output. Edit Protobuf sources under `common-grammar/src/main/proto`, not generated Java files.

## Requirements

Install the following before using the project:

- JDK 24, with `java` and `javac` available on `PATH`.
- Docker Desktop, for Kafka, the local mailbox and the scripts of workflows.
- PostgreSQL 17 and Node.js 24, unless you run everything with Docker Compose.
- No separate Maven installation is required when using `mvnw.cmd`.

Verify the Java and Docker installations:

```powershell
java -version
docker --version
docker compose version
```

## Run with Docker Compose

Docker Compose runs a complete Orka, with its own database. Only the web application and the local mailbox can be reached from outside the containers, and only from this computer.

`orka.env` holds the settings. `start.cmd` creates it on its first start; it must contain at least `ORKA_JWT_SECRET` and, for secrets of scripts, `ORKA_SECRET_KEY`: two different random texts of 32 characters or more.

```powershell
.\mvnw.cmd package -DskipTests
docker compose --env-file orka.env up --build -d
```

Then open http://localhost:8080, and http://localhost:8025 for the mail.

```powershell
docker compose --env-file orka.env logs -f automata script-executor
docker compose --env-file orka.env down      # stops it and keeps the data
docker compose --env-file orka.env down -v   # also deletes all workflows, runs and accounts in it
```

ScriptExecutor uses the Docker of the computer through its socket, which gives that container full control over Docker.

## Web application

With PostgreSQL and Docker Desktop running, one command starts Kafka, a local mailbox, the services and the web application:

```powershell
.\start.cmd
```

Open http://localhost:8080 and sign in with your email address. There are no passwords: Orka emails a 6-digit code, and a new address picks a username. Until a mail server is configured, every email stays on this computer; read it at http://localhost:8025.

To send real email, fill in the `MAIL_*` lines in `orka.env` and start again. `start.cmd` creates that file with a Gmail example, and Git ignores it.

| Page | What it is for |
| --- | --- |
| Home | What is waiting for you, how recent runs went, and whether all services are running |
| Workflows | Every workflow with its schedule, last and next run and recent runs. Pause, start, schedule or edit it here |
| A workflow | On the left all its runs in a grid (runs across, tasks down) or its graph; on the right the workflow, the run or the task that is picked |
| A run | Its tasks, a timeline, every event, and its variables. Answer, cancel or retry here |
| A task of a run | What went in and came out, and the log of its scripts, also while they run |
| Runs, Tasks, Definitions | Lists over all workflows |
| Builder | Draw a workflow |
| Alerts, Settings | What happened, whether Orka may email you about it, secrets for your scripts, tokens for programs, and light or dark colours |

Publishing a workflow again under the same name makes a new version of it. Pause and schedule belong to the workflow and stay.

Ctrl+C stops everything it started. A service that crashes is started again. It builds the services when their code has changed, and writes their output to `logs/`.

In the builder, drag tasks, states and AND/OR/NOT gates onto the canvas and draw wires between them. A task can be added empty and filled in later. The colour of a wire says what it checks. **Publish** saves the workflow in Orka. **Try it** publishes it and starts a run in which you can answer every task yourself. **JSON** shows the definition, and opens an existing one. What you draw is saved as a draft that only you can see; you can have several, and publishing ends a draft. The builder warns about places where a run could get stuck. A question can have a time to answer, with a wire for when nobody does. Wires may lead back to an earlier state; **Open** has an example of that.

To work on the web application alone, run `npm install` and `npm run dev` in `frontend/`.

## Run services locally

`start.cmd` starts everything. To run a service from an editor instead, start PostgreSQL and Kafka, then DefinitionManager and RunManager, then the others:

```powershell
.\mvnw.cmd -pl DefinitionManager spring-boot:run
.\mvnw.cmd -pl RunManager spring-boot:run
.\mvnw.cmd -pl RestService spring-boot:run
.\mvnw.cmd -pl Automata spring-boot:run
.\mvnw.cmd -pl ScriptExecutor spring-boot:run
.\mvnw.cmd -pl NotificationManager spring-boot:run
```

For local execution, the default addresses in the service YAML files are:

```text
PostgreSQL: jdbc:postgresql://localhost:5432/orka
Kafka:      localhost:9092
DefinitionManager gRPC: static://localhost:9090
RunManager gRPC:        static://localhost:7070
NotificationManager HTTP/WebSocket: http://localhost:4646
```

All services listen on this computer only. gRPC and Kafka do not ask who is calling, so never open their ports to a network. `ORKA_BIND` changes the address.

## REST API

The REST facade is available at `http://localhost:4536`. `/api/auth/**` is public. Every other route requires authentication through the `JWT_COOKIE` HTTP-only cookie that is set by signing in, and returns `401` without it.

The API currently returns Protobuf-generated message types through Spring's JSON conversion. Use the field names shown in the request contracts and inspect the response body and status code rather than assuming every error uses the same envelope.

### Authentication

Signing in uses a code sent by email. There are no passwords.

| Method | Route | Body | Result |
| --- | --- | --- | --- |
| `POST` | `/api/auth/code` | `{"email"}` | Emails a 6-digit code |
| `POST` | `/api/auth/verify` | `{"email", "code"}` | Signs in, or returns a `ticket` when the address has no account yet |
| `POST` | `/api/auth/account` | `{"ticket", "username"}` | Creates the account and signs in |
| `POST` | `/api/auth/sign-out` | none | Clears the cookie |
| `GET` | `/api/auth/session` | none | `{"user": ...}`, or `null` for `user` when nobody is signed in |
| `PUT` | `/api/me` | `{"taskEmails": false}` | Turns emails about tasks and stopped runs on or off |

A code works once, for 10 minutes and 5 tries. A new code can be asked for after a minute, at most 5 times an hour for one address. An account from before keeps its username and data: sign in with its email address.

```powershell
curl.exe -X POST http://localhost:4536/api/auth/code -H "Content-Type: application/json" -d '{"email":"alice@example.com"}'
curl.exe -c cookies.txt -X POST http://localhost:4536/api/auth/verify -H "Content-Type: application/json" -d '{"email":"alice@example.com","code":"123456"}'
```

### Notifications

NotificationManager is available at `http://localhost:4646`. These routes use the same `JWT_COOKIE` cookie:

| Method | Route | Purpose |
| --- | --- | --- |
| `GET` | `/api/notifications` | The signed-in person's notifications and how many are unread |
| `POST` | `/api/notifications/read` | Marks all as read, or one with `?id=` |

It stores a notification when a task starts waiting for a person and when a run ends, except when a scheduled run completes. It sends an email to the assignees and candidate assignees of a waiting task, and to the person who started a run that fails or is stopped. Someone who does not answer gets up to three reminders, one a day. Emails are tried again when the mail server is unreachable, and are not sent for a task that was answered in the meantime.

Authenticated websocket clients connect to:

```text
ws://localhost:4646/ws/notifications
```

The websocket handshake accepts any of the following JWT sources:

- `Authorization: Bearer <jwt>`
- `JWT_COOKIE` cookie
- `JWT` cookie
- `?token=<jwt>` query parameter

NotificationManager consumes the existing Kafka workflow topics and sends JSON notification envelopes to every connected user who may view the affected workflow run, task run, state run (through its task run), workflow definition, or task definition. It derives recipients from the authorization model in `common-grammar`; it does not require changes to the existing producers.

Clients may also publish a notification over the websocket when the authenticated user is already authorized on the target resource:

```json
{
  "type": "client.notification",
  "scope": "TASK_RUN",
  "resourceId": "task-run-id",
  "title": "Input needed",
  "message": "Please provide task input",
  "severity": "INFO",
  "payload": {}
}
```

Supported scopes are `WORKFLOW_RUN`, `TASK_RUN`, `STATE_RUN`, `WORKFLOW_DEFINITION`, `TASK_DEFINITION`, and `USER`.

### Workflow definitions

#### Create a workflow definition

`POST /create/workflowDefinition`

This route is intentionally documented with its current path. The controller annotation does not create an `/api/definition` prefix for the route below.

Request fields are defined in `common-grammar/src/main/proto/workflow_definition.proto` and include:

- `name`
- `description`
- `startTaskDefinitionName`
- `startStateDefinitionName`
- `taskDefinitions`
- `workflowVariables`
- `version`
- `creatorName`
- `authorizations`
- `failedCondition`
- `completedCondition`
- `runningCondition`

The authenticated username must match the username supplied by the request where the controller performs that check. A representative request shape is:

```json
{
  "name": "approval-workflow",
  "description": "Approval workflow",
  "startTaskDefinitionName": "approval-task",
  "startStateDefinitionName": "pending",
  "taskDefinitions": [],
  "workflowVariables": [],
  "version": 1,
  "creatorName": "alice",
  "authorizations": [],
  "failedCondition": {},
  "completedCondition": {},
  "runningCondition": {}
}
```

Do not treat the empty arrays and conditions above as a complete valid business workflow. The exact nested structure is specified by the task, state, variable, input/output, data-reference, and condition Protobuf files.

#### From a program

Create a token under Settings and send it along. It acts as whoever made it, for `/api/run/**`, `/api/definition/**` and `/create/**` only, until it ends or is deleted. Only a hash of it is stored.

```bash
curl -X POST http://localhost:8080/api/run/startWorkflow \
  -H "Authorization: Bearer $ORKA_TOKEN" -H "Content-Type: application/json" \
  -d '{"id": "<workflow definition id>", "newest": true, "variables": {"LIMIT": 5}}'
```

The id is in the address of the workflow's page and belongs to one version. With `"newest": true` the newest version is started, so the program need not change when you publish again.

#### List workflow definitions

`POST /api/definition/workflowdefinitions`

The authenticated username is used by the controller when forwarding the request. The exact request and response types are defined by `definition_manager.proto` and `all_workflow_definitions.proto`.

#### Get one workflow definition

`GET /api/definition/workflowdefinitions/{id}`

Returns the definition as JSON, for those who may view it.

#### Pause and schedule

`POST /api/definition/workflowdefinitions/{id}/settings`

```json
{ "paused": false, "cron": "30 9 * * 1-5", "zone": "Asia/Kolkata" }
```

For managers of the workflow. Fields that are left out stay as they are, and an empty `cron` removes the schedule. `"archived": true` pauses the workflow and takes it off the list; nothing is deleted. The five parts are minute, hour, day of month, month and day of week. Runs are started in the name of whoever set the schedule, with the newest version. Times missed while Orka was off are made up for by one run. At most 16 scheduled runs of a workflow are open at a time.

#### Share

`PUT /api/definition/workflowdefinitions/{id}/access` with `{"authorizations": [{"username": "bob", "authorization": "WORKFLOW_DEFINITION_CONFIGURATOR"}]}` says who else may see, start or manage the workflow, in all its versions. It replaces what was there, and is for managers.

A definition is refused with `400` when it could only fail later: names that refer to nothing, or conditions that cannot be evaluated.

### Workflow runs

All run routes require the `JWT_COOKIE` cookie.

| Method | Route | Purpose |
| --- | --- | --- |
| `POST` | `/api/run/startWorkflow` | Start a workflow run from a workflow-definition ID |
| `POST` | `/api/run/provideInput` | Provide a value for a task-run input path |
| `GET` | `/api/run/tasks` | Task runs the user may see, of the same runs as below |
| `GET` | `/api/run/workflows` | Workflow runs the user may see: the newest 300, the newest 15 of every workflow, and those that are not over. `?workflow=<definition id>` for one workflow in all its versions |
| `GET` | `/api/run/task/{id}` | Retrieve one task run |
| `GET` | `/api/run/workflow/{id}` | Retrieve one workflow run with its tasks and its last 500 events |
| `POST` | `/api/run/workflow/{id}/cancel` | End a run. For its managers, among them whoever started it |
| `POST` | `/api/run/task/{id}/retry` | Do the state a task halted in again; a failed run goes on. For the managers of the run |
| `PUT` | `/api/run/task/{id}/assignees` | Give a task to `{"assignees": ["bob"]}` and nobody else. For the managers of the run |
| `GET` | `/api/run/task/{id}/logs` | Every try of the task's scripts with what it printed, also while it runs |
| `GET`, `POST`, `DELETE` | `/api/tokens`, `/api/tokens/{id}` | One's own tokens for programs. `POST` takes `{"name", "days"}` and answers with the token, once |
| `GET`, `PUT`, `DELETE` | `/api/secrets`, `/api/secrets/{name}` | One's own secrets for scripts. `PUT` takes `{"value"}`; `GET` only gives names |
| `GET`, `PUT`, `DELETE` | `/api/drafts`, `/api/drafts/{id}` | One's own drafts: `{"name", "document"}`, with an id chosen by the client |
| `GET` | `/api/users?q=` | Up to 8 usernames that begin with the text |
| `GET` | `/api/health` | Which services were heard of in the last 35 seconds |

Start a workflow run with the fields from `StartWorkflowRunRequest`:

```json
{
  "id": "workflow-definition-id",
  "username": "alice",
  "taskRunAuthorization": [{ "name": "Approval", "taskRunAuthorizations": [{ "username": "bob", "authRole": "TASK_RUN_ASSIGNEE" }] }],
  "workflowAuthorization": [],
  "variables": { "limit": 5 }
}
```

Variables that are left out keep their defaults. A paused workflow answers `409`.

Provide task input with the fields from `ProvideInputRequest`:

```json
{
  "username": "alice",
  "taskRunId": "task-run-id",
  "path": "$.approval",
  "inputVal": "approved"
}
```

Example authenticated request:

```powershell
curl.exe -b cookies.txt -X POST http://localhost:4536/api/run/provideInput `
  -H "Content-Type: application/json" `
  -d '{"username":"alice","taskRunId":"task-run-id","path":"$.approval","inputVal":"approved"}'
```

To answer a form with several fields, send them together: `"path": "$"` with an object such as `{"approved": true, "score": 4}` as `inputVal`. The schema is checked against the whole input every time, so a form with two or more required fields can only be answered this way.

`provideInput` returns `400` when the path is malformed or the input does not match the state's schema, `404` when the task run has no active state, and `409` when the state is not waiting for input, someone else has answered, or the run has ended.

A run that ended because of its own problem has a `statusReason`.

For complex Protobuf `google.protobuf.Value` values, use the JSON representation expected by the Protobuf converter and verify the endpoint response in the running service.

## gRPC API

The internal gRPC services are defined in `common-grammar/src/main/proto` and are used by RestService. They are not protected by the REST JWT filter; network access to ports `9090` and `7070` must therefore be restricted in any non-local deployment.

### DefinitionManager service

Defined in `definition_manager.proto`:

- `CreateWorkflowDefinition(CreateWorkflowDefinitionRequest)`
- `GetAllWorkflowDefinitions(GetAllWorkflowDefinitionsRequest)`
- `GetWorkflowDefinition(GetWorkflowDefinitionRequest)`
- `UpdateWorkflowSettings(UpdateWorkflowSettingsRequest)`

### RunManager service

Defined in `run_manager.proto`:

- `startWorkflowRun(StartWorkflowRunRequest)`
- `provideInput(ProvideInputRequest)`
- `getAllWorkflowRuns(GetAllWorkflowRunsRequest)`
- `getAllTaskRuns(GetAllTaskRunsRequest)`
- `getTaskRunById(GetSingleTaskRunRequest)`
- `getWorkflowRunById(GetSingleWorkflowRunRequest)`
- `cancelWorkflowRun(RunActionRequest)`, `retryTaskRun(RunActionRequest)`, `getTaskRunLogs(RunActionRequest)`

The Maven build generates Java Protobuf classes and gRPC stubs during the `common-grammar` build. Do not add generated output to source control.

## Workflow model

A workflow definition is composed of:

- Tasks and states.
- A named start task and start state.
- Workflow variables with a declared type and default Protobuf value.
- State input and output schemas and bindings.
- Data references to constants, state input/output, or workflow variables.
- Conditions over state, failed scripts, input, output, and workflow variables.
- Optional script definitions containing a Docker image, version, entry command, timeout, maximum retries, and environment variables.
- Workflow and task authorization declarations.

The canonical schema is the set of files in `common-grammar/src/main/proto`, especially:

- `workflow_definition.proto`
- `task_definition.proto`
- `state_definition.proto`
- `script_definition.proto`
- `variable.proto`
- `input_output.proto`
- `data_reference.proto`
- `condition.proto`
- `common.proto`

Use these contracts as the source of truth for field names, enum values, nesting, and wire compatibility.

## Event-driven execution

Kafka topics are declared in `common-grammar/src/main/java/com/Orka/events/KafkaTopics.java`:

| Topic | Producer | Consumer or purpose |
| --- | --- | --- |
| `workflow-definition-created` | DefinitionManager | AuthorizationManager consumer |
| `workflow-created` | RunManager | Automata starts workflow advancement; NotificationManager broadcasts run notifications |
| `state-activated` | Automata | ScriptExecutor starts script execution; NotificationManager broadcasts state notifications |
| `script-completed` | ScriptExecutor | Automata advances after script completion; NotificationManager broadcasts script result notifications |
| `task-input-provided` | RunManager | Automata advances after external input; NotificationManager broadcasts task-input notifications |
| `workflow-finished` | Automata | NotificationManager tells the people involved that a run completed, failed or was stopped |
| `workflow-definition-created` | DefinitionManager | NotificationManager broadcasts definition-created notifications |

The normal intended flow is:

1. RestService authenticates the user and asks DefinitionManager to create a definition.
2. DefinitionManager persists the definition and publishes `workflow-definition-created`.
3. RestService asks RunManager to start a run.
4. RunManager persists the run and publishes `workflow-created`.
5. Automata consumes the workflow event, advances the state machine, and publishes `state-activated`.
6. ScriptExecutor consumes the activated state, runs the configured script, and publishes `script-completed`.
7. Automata consumes completion or input events and continues the run.
8. NotificationManager consumes the same workflow events, resolves authorized recipients from PostgreSQL, and sends websocket notifications to connected clients.

### How a task moves

After every event Automata checks the conditions of all states. Among the states whose condition holds:

- The highest priority wins.
- Among equals the task goes to a state it has not been in yet, or back to one whose condition has just become true again. Otherwise it stays.
- Entering a state again clears its last answer or output, so a person is asked anew and a script runs anew. The form starts with what was answered before.
- A value filled into a form beforehand is not an answer.
- When the `answerWithin` seconds of a state are over, it counts as failed, just as a script that failed, and a `stateFailed` condition can lead on.
- A run whose conditions lead round in circles is ended, and so is one in which a state was entered more than 1000 times.

### When something goes down

Messages can get lost, so the database decides. Every minute Automata looks for open runs in which something is overdue and carries on where a message is missing. ScriptExecutor starts scripts that were never started, and runs a script again when the program that ran it is gone. It gives up after three such losses, or when more than an hour has passed. A run in which nothing happened for a week is not set in motion again: it is ended, unless it waits for a person.

### Runs that cannot continue

After every step Automata checks whether anything can still happen: a script that is running, or a person who has yet to answer. If not, the run ends:

- It is `COMPLETED` when it has no completed condition and all its tasks are completed.
- Otherwise it is `FAILED`, with a reason that names the task and state, for example `Task "Approval" stopped at "Ask manager": no condition leads on from there.` The person who started it is notified and emailed.


Kafka is configured as a single plaintext broker with replication factor `1` in Compose. This is appropriate for local development only.

## Configuration

Service configuration is stored in each module's `src/main/resources/application.yml`.

| Variable | Default | Used by | Meaning |
| --- | --- | --- | --- |
| `PG_ADDRESS` | `jdbc:postgresql://localhost:5432/orka` | All JPA services | PostgreSQL JDBC URL |
| `KAFKA_ADDRESS` | `localhost:9092` | Kafka services | Kafka bootstrap server |
| `DM_ADDRESS` | `static://localhost:9090` | RestService and workers where configured | DefinitionManager gRPC channel |
| `RM_ADDRESS` | `static://localhost:7070` | RestService and workers where configured | RunManager gRPC channel |
| `ORKA_JWT_SECRET` | a public development key | RestService, NotificationManager | Signs the sign-in cookies. Always set it outside development. `start.cmd` creates one |
| `ORKA_URL` | `http://localhost:8080` | RestService, NotificationManager | Where people open Orka, without a slash at the end. For links in emails, and the only address whose pages may call Orka. When it begins with `https:`, the sign-in cookie is only sent over HTTPS |
| `MAIL_ENABLED` | `false` | NotificationManager | Sends emails about tasks and runs. `start.cmd` and Compose turn it on |
| `MAIL_HOST` | `localhost` | RestService, NotificationManager | SMTP host |
| `MAIL_PORT` | `1025` | RestService, NotificationManager | SMTP port |
| `MAIL_USERNAME` | empty | RestService, NotificationManager | SMTP username |
| `MAIL_PASSWORD` | empty | RestService, NotificationManager | SMTP password |
| `MAIL_FROM` | `no-reply@orka.local` | RestService, NotificationManager | Sender address |
| `MAIL_SMTP_AUTH` | `false` | RestService, NotificationManager | Enables SMTP authentication |
| `MAIL_SMTP_STARTTLS` | `false` | RestService, NotificationManager | Enables SMTP STARTTLS |
| `PG_USER`, `PG_PASSWORD` | the development account | All JPA services | Database account. Set your own outside development |
| `ORKA_BIND` | `127.0.0.1` | All services with a port | Address to listen on |
| `ORKA_SECRET_KEY` | empty; `start.cmd` creates one | RestService, ScriptExecutor | Encrypts secrets for scripts, 32 characters or more. Without it none can be stored; when it is lost they have to be entered again |
| `ORKA_SIGN_UP_DOMAINS` | empty | RestService | Email domains that may create an account, separated by commas; empty for any |
| `ORKA_CODES_PER_HOUR` | `60` | RestService | Sign-in codes that people behind one network address can ask for in an hour, together |
| `ORKA_AUTHORIZATION_MANAGER` | empty | RunManager, DefinitionManager, NotificationManager | Address of AuthorizationManager, when it is used |
| `ORKA_REMIND_AFTER` | `24h` | NotificationManager | Time between reminders; `0` for none |
| `ORKA_SCRIPTS_PARALLEL` | `4` | ScriptExecutor | Scripts that run at the same time; others wait |
| `ORKA_SCRIPT_MEMORY`, `ORKA_SCRIPT_CPUS` | `1g`, `1` | ScriptExecutor | Limits of one script |
| `ORKA_LOG`, `ORKA_SQL_LOG` | `INFO`, `WARN` | All services | Log levels. `DEBUG` shows more, or every SQL statement |
| `NOTIFICATION_ALLOWED_ORIGINS` | `http://localhost:8080,http://localhost:4536,http://localhost:4646` | NotificationManager | Comma-separated websocket origin patterns |

Configured service ports:

| Service | Configuration |
| --- | --- |
| RestService | `server.port: 4536` |
| DefinitionManager | `spring.grpc.server.port: 9090` |
| RunManager | `spring.grpc.server.port: 7070` |
| Automata | No HTTP or gRPC server port configured |
| ScriptExecutor | No HTTP port is intended; its current YAML contains a gRPC port setting that is not part of its worker role |
| NotificationManager | `server.port: 4646` |

### Database settings

The default database is PostgreSQL database `orka`, user `postgres`, at port `5432`. Hibernate is configured with `ddl-auto: update`; there are no Flyway or Liquibase migrations in the repository. All JPA services use the shared schema.

The current repository contains development credentials directly in YAML and Compose. Replace them with environment-provided secrets before sharing a deployment or exposing the services outside a trusted local network.

### CORS and cookies

RestService allows the origin in `ORKA_URL` (`http://localhost:8080` by default), all methods and headers, and credentials. The cookie is named `JWT_COOKIE`, is HTTP-only, uses `SameSite=Lax`, applies to `/`, and lasts 7 days.

NotificationManager allows websocket origins configured by `NOTIFICATION_ALLOWED_ORIGINS`. Its websocket handshake accepts the existing JWT from a bearer header, `JWT_COOKIE`, `JWT`, or a `token` query parameter.

## Persistence

`common-grammar` owns the shared entity and repository model. Persisted domains include:

- Users, hashed sign-in codes, and stored notifications.
- Workflow definitions, task definitions, state definitions, scripts, variables, conditions, and data references.
- Workflow runs, task runs, state runs, script executions, and the history of every run.
- Pause and schedule of workflows, and the heartbeats of the services.
- Workflow-definition, task-definition, workflow-run, and task-run authorization records.

Because the services share one database and Hibernate updates the schema at startup, run only compatible application versions against a database. For repeatable deployments, introduce versioned migrations before changing the schema in production.

## Testing

Run the full reactor test suite:

```powershell
.\mvnw.cmd test
```

Run tests for one module and its required dependencies:

```powershell
.\mvnw.cmd -pl DefinitionManager -am test
.\mvnw.cmd -pl AuthorizationManager -am test
.\mvnw.cmd -pl RestService -am test
```

Test the frontend. The browser tests need Google Chrome installed:

```powershell
cd frontend
npm test
npm run test:browser
```

Build and install all modules:

```powershell
.\mvnw.cmd clean install
```

Every service module and common-grammar has JUnit unit tests. They do not start Kafka, PostgreSQL, or Docker, so changes to event flow or script execution should also be tried against running services. `ORKA_LIVE=1 npm run test:browser` in `frontend/` also runs tests against a running Orka. They create accounts and runs, so give it a throwaway database.

Before a change is merged, run the narrowest relevant tests first, then the full reactor build when shared Protobuf, entity, or event contracts change.

## Development guidelines

### Contract-first changes

1. Change the relevant `.proto` file when changing a public gRPC or REST message.
2. Build `common-grammar` to regenerate Java contracts.
3. Update both the server implementation and every client using the contract.
4. Add or update tests for field compatibility, validation, status codes, and error responses.
5. Document the endpoint or event change in this README.

Do not edit generated sources under `target/generated-sources` or `target/classes`.

### Service boundaries

- Keep HTTP concerns in RestService.
- Keep workflow-definition persistence and definition gRPC operations in DefinitionManager.
- Keep run persistence and run gRPC operations in RunManager.
- Keep state-machine transitions in Automata.
- Keep process/container execution in ScriptExecutor.
- Put shared entities, repositories, Protobuf contracts, and genuinely shared utilities in common-grammar.
- Do not make workers depend on REST controller behavior.

### Events

- Treat topic names and event payloads as versioned contracts.
- Use one agreed Protobuf message per topic and keep producer and consumer payload types aligned.
- Define retry, ordering, duplicate delivery, and failure behavior for every consumer.
- Verify serialization and deserialization with an integration test when adding or changing a topic.
- Do not rely on Kafka auto-creation for production topic management.

### Authorization

Each service answers permission questions itself, from the shared database. With `ORKA_AUTHORIZATION_MANAGER=localhost:6060` in `orka.env`, RunManager, DefinitionManager and NotificationManager ask AuthorizationManager instead, and `start.cmd` starts it too. That keeps the rules in one running place, and costs time: a list of 1200 tasks took 0.8 instead of 0.4 seconds. When it cannot be reached, nobody is let in. With Docker Compose, set `ORKA_COMPOSE_AUTHORIZATION_MANAGER=authorization:6060` and add `--profile authorization`.

Orka answers one question everywhere: may this user perform this action on this resource? The model lives in `common-grammar` under `com.Orka.authorization`, and the full design is in `docs/superpowers/specs/2026-12-21-authorization-model-design.md`.

- **Actions:** `VIEW`, `START_RUN`, `PROVIDE_INPUT`, `MANAGE_ACCESS`.
- **Resources:** workflow definitions, task definitions, workflow runs, task runs.
- **Roles** are stored as grant rows on each resource. A user's actions on a resource come from their grants on it and on related resources:

| Grant held | View | Start run | Provide input | Manage access |
|---|---|---|---|---|
| Workflow definition `MANAGER` (the creator is always one) | the definition, its task definitions, all of its runs and task runs | yes | no | the definition |
| Workflow definition `CONFIGURATOR` | the definition and its task definitions | yes | no | no |
| Workflow definition `VIEWER` | the definition and its task definitions | no | no | no |
| Task definition `MANAGER` / `CONFIGURATOR` / `VIEWER` | the task definition and its workflow definition | no | no | no |
| Task definition `CANDIDATE_ASSIGNEE` | the task definition, its workflow definition, and task runs of it | no | task runs of it | no |
| Workflow run `MANAGER` (the user who started the run is always one) | the run and all its task runs | no | all its task runs | the run |
| Workflow run `CONFIGURATOR` | the run and all its task runs | no | no | no |
| Task run `ASSIGNEE` | that task run | no | that task run | no |
| Task run `VIEWER` | that task run | no | no | no |

- A definition `VIEWER` or `CONFIGURATOR` does **not** see the definition's runs; only definition managers see all runs.
- Grant lists are returned only to users with `MANAGE_ACCESS`; other viewers get the resource without its grants.
- Errors: a missing resource, or one the caller may not view, returns `404`. A resource the caller may view but not act on returns `403`. An invalid role or an unknown task name in a request returns `400`.
- The acting username always comes from the JWT; RestService overwrites any username or creator name in a request body.
- Notification recipients are the users who may view the resource. Publishing a notification requires view access to it.

Guidelines:

- Enforce authorization in the service that owns the protected resource, not only in the REST facade.
- Derive the acting username from the authenticated principal where possible; do not trust a request-body username alone.
- Add tests for owner, authorized user, unauthorized user, missing resource, and cross-user access.
- Do not expose the internal gRPC ports directly to untrusted clients.

### Scripts and containers

How a script runs:

- `/orka` is mounted into the container. The state's input is in `/orka/input.json`, and the entry command is run with `sh` from `/orka/command.sh`, so the image must contain `sh`.
- The script must write valid JSON to `/orka/output.json` and exit with code `0`. Anything else is a failed attempt.
- `timeout` is in seconds. `0` or no value means 500 seconds. The container is stopped when the time is up.
- `maxRetries` (0 to 100, default 0) is how many more times a failed script is run. The first retry waits 2 seconds (`ORKA_SCRIPT_RETRY_WAIT`), each further one twice as long, up to five minutes. Each attempt has its own `script_execution` row, and the task run's `retryCount` counts the retries.
- When the last attempt fails, the task run becomes `FAILED`, unless a condition moves it to another state. Use a `stateFailed` condition to branch on the failure:

  ```json
  {
    "name": "computeFailed",
    "stateFailed": {
      "destinationTaskDefinitionName": "Compute",
      "requiredStateDefinitionName": "Running"
    }
  }
  ```

  The same condition works in other tasks and in the workflow's `failedCondition`.
- Declared environment variables take the workflow run's value, or their default when the run has none.
- `secrets` lists names of secrets that the publisher of the workflow has saved in the settings. The script gets them as environment variables. They are stored encrypted with `ORKA_SECRET_KEY`, never leave Orka again except to a script, and are replaced by `***` in logs. Someone who publishes a copy of the workflow needs secrets of their own.
- An image is downloaded before the time limit begins.

Guidelines:

- Treat image names, commands, environment variables, and output as untrusted input.
- Scripts are limited in memory, CPU and number of processes. They can still use the network and any image, so only let people publish workflows whom you would let run programs on that computer.
- Do not allow the worker to access a host Docker socket without understanding the resulting host-level security risk.
- Persist and correlate exit code, stdout, stderr, timeout, state-run ID, and failure status.

### Database and configuration

- Never commit real passwords, JWT signing keys, or broker credentials.
- Replace `ddl-auto: update` with reviewed, versioned migrations for deployed environments.
- Keep local defaults convenient but make production configuration explicit and fail closed when required secrets are absent.
- Use health checks and readiness checks for PostgreSQL, Kafka, DefinitionManager, and RunManager before sending traffic to RestService.

## Known limitations

The following behavior is visible in the current source and should be treated as work remaining, not as a guarantee of the platform:

- ScriptExecutor depends on Docker access and expects the executed container to write `/orka/output.json` (it is the contract). See [Scripts and containers](#scripts-and-containers).
- PostgreSQL credentials are hard-coded in the current implementation. The JWT signing secret falls back to a public development key when `ORKA_JWT_SECRET` is not set. `start.cmd` and Compose always set it.
- All JPA services update the same schema concurrently.
- Compose uses the floating tags `apache/kafka:latest` and `axllent/mailpit:latest`.
- Kafka is a single-node plaintext development broker with replication factor `1`(will be scaled up soon -> number only for local develpement).
- Orka does not do HTTPS itself. Before anyone uses it over a network, put a web server with a certificate in front of port 8080 and set `ORKA_URL` to its address.
- Anyone with an email address can create an account, unless `ORKA_SIGN_UP_DOMAINS` is set.
- There is no complete API specification.

## Troubleshooting

### Compose cannot build a service image

Run `.\mvnw.cmd package -DskipTests` first. The Dockerfiles copy prebuilt JARs from `target`.

### The home page says that a service is not running

Look at the end of `logs/<service>.log`, or `docker compose --env-file orka.env logs <service>`. The services need PostgreSQL and Kafka; the scripts also need Docker.

### Authenticated requests return `401`

- Sign in first with `/api/auth/code` and `/api/auth/verify`.
- Preserve the `JWT_COOKIE` cookie with `curl.exe -c cookies.txt` and send it with `curl.exe -b cookies.txt`.
- Confirm that the request is sent to RestService on port `4536`.
- For username-checked requests, ensure the request username matches the authenticated user.

### A workflow does not progress

Open the run: the graph shows where it is, **Events** what happened, and **Logs** of a task what its script printed. Then check on the home page that all services are running.

## License and contribution information

No license or contribution policy is defined in the repository. Add those policies separately when the project owners decide on them.

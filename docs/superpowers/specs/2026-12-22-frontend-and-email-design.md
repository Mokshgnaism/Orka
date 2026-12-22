# Orka frontend, email sign-in and task notifications: design

Date: 2026-12-22
Status: approved 2026-12-22

## 1. Intent

Today a workflow is written as JSON by hand, there is no usable frontend, and nobody is told
when a task needs them. This work gives Orka:

1. a visual builder where people drop in tasks and states and connect them with typed edges;
2. sign-in with an email address and a one-time code;
3. an inbox and emails for people whose tasks are waiting for them.

Most users are **builders**. People **clearing tasks** are fewer but get their own proper
experience, not a corner of the builder.

## 2. Goals, non-goals, anti-goals

Goals
- A non-technical person can build a working workflow without seeing JSON or an expression.
- A technical person can express any and/or/not condition with gates, or type it.
- Someone who gets an email can finish the task on a phone in under a minute.
- An email goes only to someone who can act, and only once per wait.

Non-goals (this round)
- Deadlines. "Due" means "waiting for your input now".
- Several people editing one draft at the same time.
- Moving a running workflow to a newer version.
- Script logs streaming live; output appears when an attempt ends.

Anti-goals
- A canvas that shows something different from what the engine will run.
- Success messages for things that did not happen.

## 3. Approaches considered

| | Trade-off |
|---|---|
| A. Visual canvas | Easiest to understand, most work |
| B. Forms with a live graph | Exact and quick for complex conditions, slower to learn |
| C. JSON editor with a live graph | Smallest, technical people only |

**Chosen by the user: A + B**, with gates on the canvas. A JSON tab is included for import and export.

The code is new, in `frontend/` in this repo. From `workflow-conductor-hub` it takes ideas only
(graph of states, forms generated from schemas). Changing that repo instead was rejected: its
layout is built around an operator's tables, and its definition pages use mock data.

## 4. The builder

### 4.1 What is on the canvas

- **Task**: a labelled box that contains its states. Dragging the box moves its states.
- **State**: a card inside a task. Its kind is chosen when it is dropped: *Ask a person*
  (waits for input), *Run a script*, *Done*, *Cancelled*, *Step*.
- **Start**: a marker attached to exactly one state.
- **Gates**: small AND, OR and NOT dots.
- **Variable**: a chip for a workflow variable, used as the source of a variable edge.
- **Workflow completed** and **Workflow failed**: two fixed end points. They take a condition the
  same way a state does.

### 4.2 Edges are conditions

An edge runs from the state it is about to the thing it activates.

| Edge | Meaning | Look |
|---|---|---|
| Is in state | that task is currently in that state | red, solid |
| Output | a field of that state's output compared to a value | blue, solid, label `amount > 100` |
| Input | a field of that state's input compared to a value | green, solid, label |
| Script failed | that state's script failed after all retries | orange, dashed |
| Variable | a workflow variable compared to a value | purple, dotted, label |

Each type also has its own icon, so colour is never the only difference. Red is the user's choice
for "is in state"; errors on the canvas therefore use an icon and an outline, not a red line.

Drawing an edge from a state opens a small menu to pick the type. Alternatively a type is picked
first in the toolbar and then every edge drawn has that type.

### 4.3 Rules (from the user)

- A state, a NOT gate and an end point accept **exactly one** incoming edge.
- AND and OR gates accept any number of incoming edges, of any type, including from other gates.
- Every gate has one outgoing edge.
- Dropping a second edge on a state that already has one inserts a gate, and asks "all of these" (AND) or
  "any of these" (OR). Non-technical people get gates without knowing the word.
- Loops through gates are refused. Loops between states are allowed.

The user's example, `(T1 in S2 and T3 in S3) or (T1.S1 output = 4 and T2.S2 output = 5)`:

```
T1·S2 ──is in──────▶ AND ─┐
T3·S3 ──is in──────▶      ├─▶ OR ──▶ [ our state ]
T1·S1 ──output = 4─▶ AND ─┘
T2·S2 ──output = 5─▶
```

### 4.4 Turning the graph into a condition

Walk back from the state's one incoming edge. Each typed edge becomes an atomic condition with a
generated name (`c1`, `c2`, …; identical edges share a name). Each gate becomes a bracketed
expression: `( a && b )`, `( a || b )`, `( ! a )`. Two NOTs in a row cancel out. The example gives
`( ( c1 && c2 ) || ( c3 && c4 ) )`. This was run through the existing `ConditionEngine` for five
input combinations and evaluated correctly.

The reverse also works: any definition or typed expression is parsed and drawn as gates, with an
automatic layout. Canvas → JSON → canvas must keep the same meaning.

### 4.5 Side panel (the "B" half)

Selecting something opens its form. For a state: name, kind, priority, retries and script or form
fields, where its input comes from, who can do it, and **Enter when**. "Enter when" shows the same condition as
nested "all of / any of / not" rows and can be edited there; canvas and rows are two views of one
model. An advanced toggle allows typing the expression.

- **Form fields** are built from a list (name, type, required, choices), which produces the JSON
  schema. Raw schema editing is available.
- **Data mapping** (input bindings) lives here, not on the canvas, to keep the graph readable.
- "Is in state" shows a hint: it is true only *while* the task is in that state.

### 4.6 Problems, drafts, versions

- Problems are listed live and each one jumps to its place: no start, a gate with no inputs, an
  empty comparison, duplicate names, a state nothing leads to, no way to complete.
- Work is saved automatically as a **draft**. Undo and redo are supported.
- **Publish** validates on the server and creates a new version. Published versions never change;
  running workflows stay on the version they started with.
- Existing definitions open on the canvas and can be used as the start of a new draft.

## 5. Watching runs

The same canvas, read-only and live: current state highlighted, visited states ticked, failed ones
marked, edges that are true drawn strong. Selecting a state shows its input, output, script
attempts and retries. Starting a run lets the builder set variables and assign people.

## 6. Clearing tasks

- **Inbox**: only tasks waiting for me, newest first; a count in the menu for everyone.
- **Task page** (`/tasks/{id}`): workflow and task name, what is asked, any data provided for the
  decision, the form, Submit. No builder controls. Works on a phone.
- If someone else already did it, the page says so instead of failing.
- Someone who has no workflows lands on the inbox; builders land on their workflows.

## 7. Signing in

1. Enter an email. The answer is always "we sent a code", whether or not the account exists.
2. Enter the 6-digit code. It lasts 10 minutes, works once, and allows 5 tries. Only a hash is stored.
3. A new email then picks a username (permissions use it), which creates the account.

- A new code can be requested after 60 seconds, at most 5 per hour per email, with a limit per
  network address too.
- Email is stored in lower case and becomes unique. The local database has 2 accounts and no repeated emails.
- Existing accounts sign in with a code to the email they have.
- **Password login, signup and forgot-password are removed.** Leaving signup open would let anyone
  register an email they do not own. The current forgot-password endpoint also sends a link chosen
  by the caller, which can be used for phishing.
- The token and its cookie both last 7 days (today 10 days and 1 hour). The signing key comes from
  an environment variable. A sign-out endpoint is added.

## 8. Notifications

- A notification is stored per person, with read/unread, so it survives being offline. The existing
  websocket delivers it live and the bell shows it.
- **Email** is sent when a state starts waiting for input, to the task's assignees and candidate
  assignees. Workflow managers can also act, but are notified in the app only.
- At most one email per person per wait. If sending fails it is retried; if the task is finished
  first, it is dropped.
- The builder is notified in the app when their run completes or fails, or a script runs out of retries.
- Each person can turn task emails off in settings. Codes are always sent.
- Email contents: what is needed, workflow name, a button to the task page. No task data, because
  email is not private.
- Any SMTP provider works through settings. In development, Mailpit is added to Docker Compose and
  catches all email locally, so nothing real is sent by accident.

## 9. Backend changes

| Service | Change |
|---|---|
| common-grammar | Expressions may omit spaces around brackets and use double NOT. Four stored conditions, such as `(A && B) \|\| C`, cannot be read today. |
| DefinitionManager | Drafts; read one definition in full; version numbers assigned per workflow; reject unknown names and broken expressions on publish |
| RunManager | Tasks waiting for me; script attempts; which conditions are true |
| RestService | Code sign-in; the endpoints above; find a username when assigning people (3+ letters, usernames only) |
| NotificationManager | Stored notifications, task emails with retry, email settings; forgot-password removed |

Every new endpoint goes through the existing authorization model. A draft is visible only to its owner.

## 10. How it is built

- React, TypeScript, Vite, Tailwind, React Flow for the canvas, TanStack Query for data.
- The builder's core (graph ↔ definition, validation) is plain TypeScript with no UI, tested on its own.
- The browser talks to one address; the dev server and the production web server forward to the services.
- Look: light by default with a dark option, roomy, friendly wording, no raw IDs unless asked for.
- Keyboard and screen-reader users can build through the side panel without the canvas.

## 11. Order of work

Each stage is usable and gets its own plan.

1. **Builder canvas**: tasks, states, edges, gates, side panel, JSON import and export. It runs in
   the browser with no backend, so the look and feel can be judged first.
2. **Sign-in by email code**, app shell, Mailpit.
3. **Drafts, publish, versions, live runs.**
4. **Inbox, task page, stored notifications, task emails.**

## 12. Testing

- Graph ↔ definition: generated graphs are converted both ways and compared by truth table.
- Exported definitions are published to the real backend and run, including the example in 4.3.
- Codes: expiry, reuse, too many tries, limits, unknown email gives the same answer.
- Emails: right people, one per wait, retry, none after completion, opted out; checked in Mailpit.
- Browser tests: build and run a workflow; open an email link and finish a task at phone size.

## 13. Left to the builder

Exact visual design, layout algorithm, table and endpoint names, and the wording of messages.

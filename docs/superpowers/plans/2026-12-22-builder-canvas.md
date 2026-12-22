# Builder canvas (stage 1) implementation plan

**Goal:** a visual workflow builder in the browser, with typed edges and gates, that imports and exports real Orka definitions.

**Architecture:** `frontend/src/model` is plain TypeScript with no UI: one immutable document holds the graph, and
conditions are read from and written to its edges. A zustand store adds undo, selection and autosave. React Flow
draws the document; the side panel edits the same document.

**Spec:** docs/superpowers/specs/2026-12-22-frontend-and-email-design.md (section 4; section 11 stage 1)

## Constraints
- A state, a NOT gate and an end point accept exactly one incoming edge. AND/OR accept any number. A gate has one outgoing edge.
- The canvas must never show something different from what is exported. Import refuses what it cannot represent.
- Edge colours: in state red, output blue, input green, script failed orange dashed, variable purple dotted; each with an icon.
- Only wires carry colour; everything else is neutral. Light by default, dark option.

## Tasks
1. **Engine fixes** (common-grammar, DefinitionManager): expressions without spaces and double NOT; NOT_EQUAL on numbers;
   start state looked up inside the start task. Each with a failing test first.
2. **Model** (`model/types, condition, graph, definition, schema, validate, layout`). Tests: truth-table round trip on random
   graphs, the user's T1/T2/T3 example, the in-degree rule, import of the existing approval definition, refusal of unknown names.
3. **Store**: undo/redo, drag as one step, autosave.
4. **Canvas**: tasks, states, gates, variables, end points, wires, the "which kind" and "all or any" menus.
5. **Side panel**: state, task, wire, workflow; "Enter when" rows and typed expression; form fields; data mapping.
6. **Problems, JSON import/export, examples, theme.**
7. **Proof**: browser test that builds a workflow by hand; exported JSON published to the real backend and run.

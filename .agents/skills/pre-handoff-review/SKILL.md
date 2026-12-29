---
name: pre-handoff-review
description: Run a fresh-context adversarial diff review before declaring any multi-file or multi-commit implementation done. Catches frontend/backend drift, persistence bugs, undo/redo ordering, edge-case inputs, type collisions, and stale docs before the user reviews.
---

# Pre-Handoff Adversarial Diff Review

Run this gate whenever a task modifies multiple files, crosses layers (core / REST / MCP / frontend), or changes parser, solver, control, or persistence behavior.

## Why
An agent that just wrote a change carries confirmation bias toward the happy path it designed. A **fresh-context read-only subagent** inspecting only the git diff catches the subtle edge cases and cross-layer mismatches that single-pass self-review misses.

## Procedure

### 1. Run the mechanical gate first
```powershell
pwsh -File scripts/check-diff-hygiene.ps1
pwsh -File scripts/verify-all.ps1
# or in Windows PowerShell 5.1:
powershell -ExecutionPolicy Bypass -File scripts/check-diff-hygiene.ps1
powershell -ExecutionPolicy Bypass -File scripts/verify-all.ps1
```
(`check-diff-hygiene.ps1` checks UTF-8 BOMs, unused `private static final` Java constants, ESLint on changed `frontend/src/*.ts(x)` files, and reminds you to run sibling-state greps when `*Status*` enums gain new constants. `verify-all.ps1` includes backend tests, frontend `tsc --noEmit` + Vitest + `build:spring`, and headless `scripts/verify-examples.py` on an isolated ephemeral port. Use `-SkipExamples` only for quick intermediate iterations.)

### 2. Spawn a fresh-context read-only review subagent
Call `invoke_subagent` with `TypeName: "research"` and `Role: "Adversarial Diff Reviewer"`, passing the base ref (e.g. `HEAD~1` or branch merge base) and this exact **10-point Adversarial Review Protocol** prompt template:

```text
Review `git diff <base>..HEAD` (or uncommitted `git diff`). Assume there are at least 3 subtle bugs. Do NOT edit files. Report findings ordered by severity (High / Medium / Low) with exact file paths and line numbers.

Check specifically for:
1. Enum / state-machine exhaustiveness across ALL transports & endpoints: grep sibling states (e.g. COMPLETED, FAILED) across REST GET/POST/DELETE/export, SSE listeners, WebSocket/STOMP broadcasts, MCP `GeckoTools.java` docstrings, and frontend hooks/components.
2. Failure, exception & fallback-arm safety: every `status == X || fallbackFlag` branch must NEVER swallow `FAILED`/exceptions, overwrite partial arrays into mismatched lengths, or retain broken sessions/resources.
3. Async error recovery & state-machine completeness: optimistic UI `RUNNING`/progress resets MUST re-attach streams/polling if the server already accepted the job, and restore accurate progress for intermediate states (e.g. `TIMED_OUT`, `PAUSED`).
4. Multi-surface shared settings round-trips: toolbar, sidebar, and modal surfaces must preserve ALL optional fields on patch, persist edits to lifted state, sync clear (`undefined -> ''`), and reset on `circuitId` switch.
5. Validator-vs-engine limit parity & dead-code sweep: every changed validation limit must match the underlying engine's real guard; grep and remove dead constants, unused fields, and stale Javadoc/MCP descriptions.
6. Boundary, off-by-one & safe-default invariants: check `maxRows == 1`, post-increment `currentTime` vs `lastCompletedTime`, floating-point epsilon consistency across UI views, and safe `false` defaults for server capability flags.
7. Persistence & serialization: raw vs. semantic fields (e.g. rawTerminal*Labels), writer mutating live models, clearing a field falling back to stale legacy slots, multiline escaping.
8. Undo/redo ordering: snapshots of all mutated components/wires, redo applying wire/position moves before terminal-based lookups.
9. Edge-case inputs: first step (t = 0 / committedSteps = 0), coarse dt (>= period), negative gains/signs, empty/whitespace/blank CSV cells, duplicate + missing grid cells, NaN/Inf/invalid strings coerced silently to 0.
10. Type/slot collisions & stale references: grep renamed type IDs, constants, and parameter keys across Java, TypeScript, .ipes examples, and MCP reference docs.
```

### 3. Fix, re-run, and report
Fix every High/Medium finding (and cheap Low findings), re-run affected tests (plus `scripts/check-diff-hygiene.ps1` / `scripts/verify-all.ps1`), and only then report completion to the user.

## Swarm Verifier Rule
In `/swarm` runs, the verifier MUST:
1. Execute this exact 10-point Adversarial Review Protocol prompt (never a happy-path confirmation checklist).
2. Run `powershell -ExecutionPolicy Bypass -File scripts/check-diff-hygiene.ps1` and include its findings in the report.
3. Route every High, Medium, and Low finding back to the owning author before declaring the task done.

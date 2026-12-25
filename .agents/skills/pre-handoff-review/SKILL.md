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
pwsh -File scripts/verify-all.ps1
# or in Windows PowerShell 5.1:
powershell -ExecutionPolicy Bypass -File scripts/verify-all.ps1
```
(Includes backend tests, frontend `tsc --noEmit` + Vitest + `build:spring`, and headless `scripts/verify-examples.py` on an isolated ephemeral port. Use `-SkipExamples` only for quick intermediate iterations.)

### 2. Spawn a fresh-context read-only review subagent
Call `invoke_subagent` with `TypeName: "research"` and `Role: "Adversarial Diff Reviewer"`, passing the base ref (e.g. `HEAD~1` or branch merge base) and this exact prompt template:

```text
Review `git diff <base>..HEAD` (or uncommitted `git diff`). Assume there are at least 3 subtle bugs. Do NOT edit files. Report findings ordered by severity (High / Medium / Low) with exact file paths and line numbers.

Check specifically for:
1. Cross-layer parity: frontend vs. backend normalization (case sensitivity, leading '/', sentinel values), validation rules, header/CSV parsing, type IDs, and named parameter registries.
2. Persistence & serialization: raw vs. semantic fields (e.g. rawTerminal*Labels), writer mutating live models, clearing a field falling back to stale legacy slots, multiline escaping.
3. Undo/redo ordering: snapshots of all mutated components/wires, redo applying wire/position moves before terminal-based lookups.
4. Edge-case inputs: first step (t = 0 / committedSteps = 0), coarse dt (>= period), negative gains/signs, empty/whitespace/blank CSV cells, duplicate + missing grid cells, NaN/Inf/invalid strings coerced silently to 0.
5. Type/slot collisions & stale references: grep renamed type IDs, constants, and parameter keys across Java, TypeScript, .ipes examples, and MCP reference docs.
6. Dead code / duplicate table rows / misleading comments.
```

### 3. Fix, re-run, and report
Fix every High/Medium finding (and cheap Low findings), re-run affected tests (or `scripts/verify-all.ps1`), and only then report completion to the user.

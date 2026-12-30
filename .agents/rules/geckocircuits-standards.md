# GeckoCIRCUITS Development & Build Standards

## Pre-Handoff Mechanical Gate (Read First)
Before declaring any multi-file, cross-layer, parser, solver, or persistence task done:
1. Run `powershell -ExecutionPolicy Bypass -File scripts/check-diff-hygiene.ps1` (UTF-8 BOM check, unused `private static final` Java constants, ESLint on changed `frontend/{src,test}/*.ts(x)` files, sibling-state grep reminders for new `*Status*` enum constants, `scripts/quality-audit.py --fail-on medium`, and conditional `scripts/check-docs.py` / `cargo fmt --check`).
2. Run `python scripts/check-ci.py --changed` (scoped CI parity for changed files; installed automatically as `.githooks/pre-push`) or `powershell -ExecutionPolicy Bypass -File scripts/verify-all.ps1` (full gate: `quality-audit.py`, `check-docs.py`, frontend `lint` + `test:coverage` + `npm audit --audit-level=high` + `build:spring`, backend `mvn verify` with JaCoCo + Failsafe ITs, headless `scripts/verify-examples.py` on an isolated ephemeral port, and desktop Rust `fmt`/`clippy`/`test`/`check`). Use `-SkipExamples` only for quick intermediate iterations.
3. Run a `git grep` whenever renaming any type ID, constant, or parameter key (catches stale comments, examples, and MCP markdown tables).
4. Always run a sibling-state grep across REST/WebSocket/SSE/MCP/UI when adding a new status enum value.
5. For any parser/validator change, verify parity fixtures in `tests/fixtures/fem_flux_map_parity.txt` (empty, blank cell, duplicate+missing cell, preamble word collision, unit-bracket headers).
6. For any stateful control/machine block, verify first step (`t = 0`), coarse `dt`, negative gain, and reset/init parity.
7. For any multi-file or multi-commit change, read `.agents/skills/pre-handoff-review/SKILL.md` and run a **fresh-context read-only diff review subagent** using the **14-point adversarial protocol** before reporting completion. Check `git status -s` for unstaged/untracked files before handoff so changes are not left half-staged. In `/swarm` runs, verifiers must run the full 14-point `.agents/skills/pre-handoff-review/SKILL.md` adversarial protocol and report `git status -s` staging consistency.

## Compilation & Warning Standards
- **Zero-Warning Goal**: All code modifications must compile with 0 javac warnings.
- **Mandatory Final Cleanup Pass**: After making substantive code changes, refactorings, or completing tasks/phases, ALWAYS perform an explicit cleanup inspection on all modified files before handoff:
  - Remove all unused imports (including leftover, dead, or duplicate import blocks).
  - Remove unused local variables, unused private fields, and orphaned/dead private helper methods created during development.
  - Remove redundant or unnecessary `@SuppressWarnings` annotations (e.g. `@SuppressWarnings("unchecked")` when types are safely inferred).
  - Ensure equality assertions and `equals()` comparisons compare compatible types (e.g. cast/type as `Object` to avoid unlikely argument type warnings).
- **Linter & Compiler Cleanliness Verification**: Check compiler/linter diagnostics (including `-Xlint:all` and IDE problem markers) across all modified files before declaring work finished. Clean code hygiene is mandatory, not an afterthought.
- **Architectural Fixes Over Suppression**: When addressing deprecations, build warnings, or runtime warnings, never merely suppress, silence, or disable warning output (e.g., passing JVM suppression flags like `--sun-misc-unsafe-memory-access=allow`, adding catch-all compiler suppression, or silencing stderr). Always investigate and fix the root architectural cause by migrating to standard APIs, modern class-loading strategies, or compliant configurations.
- **Serialization**: Any class implementing `java.io.Serializable` or extending `Exception`/`RuntimeException` must declare `private static final long serialVersionUID = 1L;`.
- **Generics**: Use type-safe generic collections (`Collections.emptyList()`, `List<T>`) instead of legacy raw types (`Collections.EMPTY_LIST`, raw `Vector`).
- **Constructor Safety**: Prevent `this-escape` warnings by making constructor-called methods `private` or `final`, or adding `@SuppressWarnings("this-escape")` where architecturally necessary.

## Modern JDK (Java 25+) & Build Tooling Standards
- **Maven Guice Compatibility**: When running Maven builds on modern JDKs (JDK 24+ / 25), configure Guice to use child classloaders via `-Dguice_custom_class_loading=CHILD` (in `.mvn/jvm.config` and launcher scripts `MAVEN_OPTS`). This avoids terminally deprecated `sun.misc.Unsafe.staticFieldBase` calls from `HiddenClassDefiner` and uses standard `ClassLoader` hierarchies instead.
- **Repository JVM Config**: Always keep `.mvn/jvm.config` checked into source control so that command-line, IDE, and CI builds automatically inherit compliant JVM parameters.

## Testing & Verification Standards
- **No Test Skipping**: When verifying changes or running tests, never skip tests (`-DskipTests` is only for rapid intermediate compile checks). Always run `mvn test` before finalizing or merging changes.
- **Exhaustive Field Fidelity**: When implementing parsers, serializers, or data models, tests must assert exact equality for every single modeled attribute, array, connection, identifier, flag, and metadata field. Never settle for superficial smoke checks.
- **Complete Downstream Integration**: When adding core capabilities (e.g., serialization, new model types), always complete the integration in downstream consumers (services, controllers, netlist builders) and add full test coverage across all layers.
- **Frontend Test Directory Import Paths**: Tests in `frontend/test/` reside outside the `src/` tree; any imports of source modules, models, geometry, or types MUST use `../src/...` (e.g. `import type { Point } from '../src/model/types'`, never `../model/types`). Verify full compilation with `tsc --noEmit` before committing.

## Circuit & Example Quality Gate (MANDATORY before declaring ANY circuit or UI task done)
Whether modifying bundled examples (`frontend/src/model/examples.ts` + `examples/*.ipes` + `examples/manifest.json`) **OR authoring a standalone test/demo `.ipes` circuit**, and whenever changing schematic symbols, file open/save flows, or engine semantics, work is **not done** until ALL of the following pass:

### Universal Gate (Applies to ALL `.ipes` circuits & UI/symbol changes)
1. **Zero DRC Errors or Simulation Warnings**: Every authored circuit must pass backend/frontend DRC and headless/GUI simulation with **0 errors and 0 warnings** (`Open Control Wire`, dangling outputs, `NATIVEC_LOAD_ERROR`, etc.). Never leave open/dangling control wire stubs attached to unused/monitor-only block outputs — either terminate them at valid sink blocks or omit stub wires when recording signals directly.
2. **Readable Schematic & Zero Label/Pin Overlap**:
   - Leave generous grid spacing between power/control blocks (`>= 4–6` grid units between inline blocks, `>= 3–4` vertical grid units between stacked probes feeding multi-pin blocks, and clear horizontal wire leads before bends) so wire label pills, component names, and parameter text never collide.
   - Multi-pin blocks (`typ 88` NativeC, `typ 1016`/`61` Script/Java, `PWM`, etc.) must keep dynamically sized chassis boxes and pin labels (`in`/`out`, signal badges) readable and non-overlapping.
3. **Browser + Desktop Parity for File-Relative Resources**: Browsers (`<input type="file">`, `showOpenFilePicker()`) expose only a bare filename, never the host folder path. When a circuit references relative external assets (such as NativeC `.dll`/`.so`/`.dylib` files), verify the actual browser `File → Open` workflow as well as Tauri native Open and headless CLI execution so relative lookup does not silently resolve against the backend working directory.
4. **Live GUI Visual Inspection Gate (MANDATORY before handoff)**: Headless tests and unit tests (`vitest`) cannot catch overlapping SVG labels, crowded wire bundles, or browser vs. Tauri file-open path mismatches. Before reporting completion:
   - Open the circuit in the running app/browser via the real user workflow (`File → Open` or Examples menu), click **Run (`F5`)**, and visually inspect screenshots of the **Schematic canvas**, **Diagnostics & DRC drawer**, and **Osci waveform tab**.
   - Confirm: (a) clean, legible schematic with no overlapping wire labels/pins/notes, (b) `0` errors and `0` warnings in Diagnostics & DRC, and (c) populated scope curves matching physical expectations.

### Bundled Example-Specific Requirements
Bundled examples are user-facing products, not test fixtures. They exist in TWO synchronized locations:
1. `frontend/src/model/examples.ts` (embedded TypeScript constants for offline fallback and unit tests), AND
2. `examples/*.ipes` + `examples/manifest.json` on disk (served dynamically by the backend at `GET /gecko/api/v1/examples`).

For bundled examples, ALSO ensure:
1. **Dual-Location Parity & Synchronization**: Any addition or modification to an example must update BOTH `frontend/src/model/examples.ts` AND `examples/*.ipes` on disk (along with `examples/manifest.json` and `examples/README.md`). Running `npm --prefix frontend test test/examples.test.ts` must pass to guarantee exact byte parity between disk files and TypeScript constants.
2. **Zero Deprecated Scopes**: Modern examples must NEVER contain physical `SCOPE` component blocks (`typ 5` or `idStringDialog SCOPE`) or obsolete wires connected to them. Instead, signals must be captured via observational probes (`VOLT`, `AMP`) and organized in `<graphRegisters>` blocks (`<graphRegister>` with channel assignments).
3. **Documentation Card Dimensions**: Every schematic documentation card (`NOTE.1`, `typ 2001`) must be sized with `boxWidth >= 34` and `boxHeight >= 24` so that headings, markdown lists, LaTeX formulas, and observed signal summaries are fully visible without truncation or scrollbars.
4. **Template String Backslash Escaping**: Inside TypeScript template strings in `examples.ts`, all closing tags (`<\\Verbindung>`, `<\\ElementLK>`, `<\\graphRegisters>`, `<\\graphRegister>`) must use double backslashes (`\\`). A single backslash before `g` or other non-escape characters will be stripped by JavaScript during string evaluation, corrupting the closing tag.
5. **Headless simulation gate**: `python scripts/verify-examples.py` (all examples, exit 0). It runs every example through the REST engine and asserts structural validity (COMPLETED, all `dataContainerSignals[]` recorded, finite, non-degenerate) plus per-example physics plausibility (steady-state windows, ripple bounds, power factor) in its `ASSERTIONS` table.
6. **New examples get assertions**: When adding an example, add its entry to the `ASSERTIONS` table in `scripts/verify-examples.py` with windows derived from circuit theory (V = Vin·D, 1/(1−D), τ = RC, P/(ω·C·V) ripple, diode drops), not from eyeballing the simulation output. Ranges ±20% or generous — the gate catches broken physics, not engineering taste.
7. **Frontend suite**: `npx vitest run` + `npx tsc --noEmit` in `frontend/` (including `test/examples.test.ts` and `test/examples.connectivity.test.ts`: orthogonal wires, pins touched, no badge/label collisions).
8. **GUI smoke test**: Load the changed example in the web editor (Examples menu → run F5) and confirm the scope renders the promised channels with plausible shapes. Static tests cannot catch a flat-lined scope channel.
9. **Name-coupling rule**: every scope input label, `dataContainerSignals[]` entry, and `savedSignalNames[]` entry must exactly match a producer's output label (`labelEndKnoten[]`). A mismatch records a dangling constant-zero signal — the signature bug of example breakage (caught by check 1's stuck-at-zero rule).

Known-good reference values live in the `ASSERTIONS` table; if physics-verification fails, fix the example (or the engine), never the window — windows are derived from theory, and widening one requires a stated physical justification in the commit message.

## Task Completeness & Definition of Done
- **No Premature Completion**: Never declare a task, goal, or milestone complete until all subtasks, edge cases, downstream integrations, visual UI checks, and architectural plan requirements are fully implemented and verified in the real runtime environment.
- **Plan Cross-Check**: Before finishing any phase or task, explicitly review the requirements checklist in the plan/specification document line-by-line.
- **Clean Refactoring**: Eliminate code duplication immediately (e.g., share utility methods across core and builders) rather than leaving duplicate logic in place.
- **Code Hygiene Gate Before Handoff**: A task or phase is NEVER complete if modified files retain dangling scratch variables, unused imports, dead private helpers, or uninspected compiler warnings. Always perform the Mandatory Final Cleanup Pass before reporting completion or requesting user review.

## CI & GitHub Actions Standards
- Keep GitHub Actions on current major versions (`actions/checkout@v7`, `actions/setup-java@v6`, `actions/setup-python@v7`, `actions/setup-node@v7`, `actions/upload-artifact@v7`, `actions/download-artifact@v8`, `actions/cache@v6`, `softprops/action-gh-release@v3`).

## OS Subprocess, Local Bridge & Cross-Platform Safety
- **Subprocess, Pipe & Timeout Safety**: Call `waitFor(timeout)` before blocking stdout reads; drain stdout and stderr on dedicated or virtual threads (never `ForkJoinPool.commonPool()`, which starves on 1-core JVMs); kill `process.descendants()` before `destroyForcibly()`; check `exitValue()` explicitly instead of swallowing crashes as cancel; strip only `\r`/`\n` from returned paths (never `.trim()`).
- **Filesystem, Symlink & Local-Bridge HTTP Security**: Walk paths with `LinkOption.NOFOLLOW_LINKS` so dangling symlinks cannot bypass directory allowlists; refuse writing through symlink targets; approve both canonical real parent and lexical parent for symlinked files; reject proxy headers (`X-Forwarded-For`, `Forwarded`, `X-Real-IP`, `X-Forwarded-Host`); parse loopback IPs numerically (no DNS); validate `Host` and `Origin`; never overload a single HTTP status code (`403`/`404`) for both "bridge unavailable" and "permission denied / file not found"; gate every endpoint when a feature-disable flag is off.
- **Cross-Platform OS Portability (Windows / macOS / Linux)**: Check headless display variables (`DISPLAY`/`WAYLAND_DISPLAY`); activate foreground dialogs; keep trailing `/` on POSIX directory pickers; use exact tool filter syntax (`zenity` vs `kdialog`); normalize `\` <-> `/` across persisted relative paths; avoid host-dependent `Path.of("/posix")` assertions in cross-platform tests.
- **Frontend Async UX, Reactivity & Module Boundaries**: Wrap every `async` UI handler in `try/catch` with user-visible error feedback; preserve transient browser user activation (`input.click()` synchronously when native dialogs are unavailable); keep `react` imports out of framework-agnostic bridge/API modules; never clear active listeners in test reset helpers; retry transient probe errors; keep `useCallback` deps complete; pair every new branch (hooks, errors, symlinks, 404 fallbacks) with unit tests.

## Desktop Packaging
- Local native packaging is executed via `scripts/desktop/build-all.bat` (Windows), `scripts/desktop/build-all.sh` (Linux/macOS), or `python scripts/desktop/build-engine.py` followed by `cargo tauri build`.

## Systematic Code Review & Refactoring Invariants
When conducting codebase reviews or refactorings across GeckoCIRCUITS (frontend or backend):
- **Documentation**: Every class, interface, enum, and method must have complete Javadoc/TSDoc detailing parameters, return values, exceptions, and physical/electrical meaning.
- **No Magic Numbers**: Numeric literals (tolerances, port IDs, solver codes, step counts) and sentinel strings must be centralized as typed enums or named constants in dedicated constants classes.
- **No Ad-Hoc Heuristics**: Prefer typed polymorphism, component schemas, or explicit metadata over fragile name-prefix checking.
- **No Unfinished Implementations**: Never leave stub methods or incomplete downstream consumers. Ensure full end-to-end integration.
- **Zero Duplication**: Extract shared algorithms and utilities to common packages immediately.
- **High Test Coverage**: Every refactored or new class must be paired with comprehensive unit tests achieving maximum feasible coverage (>90%).
- **Strict Typechecking Gate**: In TypeScript frontend modules, test verification must enforce full compiler typechecking (`tsc --noEmit`) in addition to runtime unit tests, ensuring no literal type narrowing, invalid props, or mock type mismatches go undetected.
- **Phased Commit Cadence**: Maintain an active review plan markdown document, verify clean test runs at each phase (zero javac warnings, zero test failures), and commit progress progressively.

## Frontend & Cross-Layer Defensive Design Standards
- **Defensive Helper Scrutiny & Strict Isolation**: Before reusing an existing helper function (especially for filtering, net resolution, or signal extraction), inspect its implementation for hidden fallback behaviors. If a requirement mandates strict isolation (e.g. "no signals outside this instrument"), implement or verify a strict non-fallback variant (`strictScopeChannels`) rather than silently inheriting loose fallbacks.
- **Cross-Layer Single Source of Truth for Model Keys**: When introducing component parameters, persistence keys, or IPC messages shared between backend and frontend (or across parser, writer, and REST API), always declare a centralized constants definition (e.g. `ScopeSettingsKeys.java` in Java and `SCOPE_SETTING_KEYS` in TypeScript `constants.ts`). Never duplicate raw string literals across modules.
- **Type-Safe Workspace Navigation & Identifiers**: Never perform ad-hoc string slicing or manual prefix concatenation (`id.slice('scope:'.length)`) in UI components. Centralize navigation IDs into typed constructor and discriminator functions (e.g. `scopeTabId(name)`, `isScopeTab(id)`, `extractScopeName(id)`).
- **Defensive Action & Concurrency Guards**: Any action that launches asynchronous execution, simulation runs, or server operations (including keyboard shortcuts like `F5` or toolbar buttons) must guard against concurrent re-entry or double-submission (e.g., verifying `!isSimRunning`).
- **Zero Inline Layout Styling**: Avoid inline JSX `style={{ ... }}` objects for layout containers, progress bars, spinners, or indicators. Define explicit CSS classes in `styles.css` using theme design tokens.
- **Complete Shared Settings Patches**: Never construct partial `SimRunSettings` patches that drop optional fields; always merge all optional keys and sync set + clear (`undefined -> ''`) + `circuitId` reset across toolbar, sidebar, and modal surfaces.
- **Enum Sibling-State Exhaustiveness**: When adding a new status enum value, grep sibling states (e.g. `COMPLETED`/`FAILED`) across REST GET/POST/DELETE/export, SSE listeners, WebSocket/STOMP broadcasts, MCP `GeckoTools.java` docstrings, and frontend hooks/components.

## Component Terminal & Geometry Parity Standards (Cross-Layer)
- **Explicit Terminal Cardinality**: When creating or modifying single-terminal or multi-terminal components (e.g., `LK_GLOBAL_TERMINAL`, measurement probes, couplers), explicitly specify terminal arrays in `geometry.ts` (`terminalPositionsWithPinMode`), `componentSchema.ts`, and `ComponentTerminals.java`. Never allow single-terminal components to fall through to standard two-port defaults (`±TWO_PORT_DIST`), which leaves phantom unconnected terminals on canvas.
- **Base Orientation & Visual Rotation Alignment**: In `symbols.tsx`, the base SVG orientation of an upright component (such as Ground with stem pointing up) must correspond to orientation angle 0° at default `NORTH_SOUTH` (503). Ensure 90° clockwise rotation steps match `flowVector` so drawn leads and electrical pin hit-targets stay synchronized in all 4 orientations.
- **Netlist Terminal Bounds**: In `NetlistBuilder.java`, loops mapping component terminals must strictly respect each component's terminal count (`termCount = 1` for single-port components) to prevent phantom ground node stamping.
- **Schematic Label Clearance**: For single-port components with vertical connection stems, position component text labels offset to the side of the symbol body rather than centered above/below the terminal stem to prevent collisions with connected wires.

## Electrical Simulation & Power Supply Modeling Invariants
- **Peak Amplitude vs. RMS Invariant**: Sinusoidal source parameters in GeckoCIRCUITS (`LK_U`, `LK_I`, subtype 402) are **Peak Amplitude ($V_{\text{peak}}$)**, NOT RMS voltage. When modeling AC mains (e.g. 230 V RMS), always use $V_{\text{RMS}} \cdot \sqrt{2} \approx 325.27\text{ V}$.
- **Mains Rectifier Bulk Capacitance Sizing**: In offline AC-DC circuits with 50 Hz full-bridge rectification (100 Hz ripple, $\Delta t \approx 8\text{–}10\text{ ms}$ discharge interval), bulk filter capacitors must be sized for load hold-up: $C_{\text{bulk}} \ge (I_{\text{dc}} \cdot \Delta t) / \Delta V_{\text{ripple}}$. Open-loop buck converters directly reflect DC-bus sag; undersized capacitors collapse intermediate voltage and reduce average output voltage proportionally.

## Schematic Validation & Diagnostic Usability
- **Named Component Context in Coordinate Warnings**: When emitting validation notices citing schematic grid coordinates `(x, y)` (such as duplicate overlapping wires or unconnected ends), always resolve the nearest named component (e.g., `near 'D_3'`) so diagnostics are immediately human-actionable without grid hunting.
- **Orthogonal Crossing Net Isolation**: Wires that merely cross orthogonally without terminating at the crossing point must remain isolated electrical nets.

## Canvas Manipulators & Interactive Shape Resizing
When implementing or modifying interactive mouse manipulators (such as 8-point bounding box resize handles on notes, shapes, or instruments):
- **Opposite-Anchor Pinning Math**: Dragging edge or corner handles that move origin coordinates (`nw`, `n`, `ne`, `w`, `sw`) must keep the opposite edges/corners strictly pinned in place. Always clamp deltas against explicit minimum and maximum bounds (`MIN_WIDTH`, `MIN_HEIGHT`) so shapes can never invert or shrink below readable dimensions.
- **Event Propagation Isolation**: All manipulator handles and controls must invoke `e.stopPropagation()` and `e.preventDefault()` on `onMouseDown` to prevent triggering component dragging (`DRAG_START`), canvas selection marquees, or canvas panning.
- **Window-Level Drag Tracking**: Use global `window.addEventListener` for `mousemove` and `mouseup` while dragging is active so mouse tracking remains continuous even if the cursor moves outside the SVG canvas or over native toolbars.
- **Cancellation Invariant**: Listen for the `Escape` keydown during active drags to immediately abort the manipulation and revert to original dimensions without committing changes.
- **Cursor Flicker Prevention**: Lock the document body cursor (`document.body.style.cursor`) to the handle's resize cursor during active drag so the cursor remains consistent during rapid mouse movements.
- **Optimistic State Synchronization**: Update editor state in the local store optimistically on mouse release (`COMPONENT_UPSERT`) to prevent visual layout flicker while the asynchronous backend patch request is in flight.


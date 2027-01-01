# GeckoCIRCUITS Quality Audit Plan

Status: active
Last updated: 2026-12-25

## 1. Objective

Systematically find and retire AI slop, bugs, unfinished implementations, wrong
documentation, and outdated library usage across the repository. The audit
detects observable failure signatures, requires evidence for every finding, and
ratchets against a checked-in baseline so existing debt is triaged while new
debt fails CI.

## 2. Principles

1. Evidence first: a finding needs a file/line, reproducer, contract mismatch, or
   failing check. Findings without evidence are discarded.
2. Deterministic before semantic: cheap automated scans run on every change;
   LLM/agent review is reserved for high-risk slices and must be verified by a
   second pass.
3. Never rely on "AI detector" heuristics or authorship guesses.
4. The audit itself must not become slop: every detector must be case-sensitive,
   allowlist-aware, and verified against false positives.
5. Every confirmed escape becomes a regression test, lint rule, contract check,
   or a new rule in `.agents/rules/geckocircuits-standards.md`.

## 3. Existing infrastructure to build on (do not duplicate)

- `scripts/verify-all.ps1`: backend tests, frontend typecheck + Vitest +
  `build:spring`, and headless `scripts/verify-examples.py`.
- `.github/workflows/ci.yml`, `desktop.yml`, `docs.yml`: Maven verify, frontend
  typecheck/tests/build, desktop `cargo fmt --check`, `clippy -D warnings`,
  `cargo test`, and docs deployment.
- `tools/parity/` + golden CSVs + `run-parity.ps1` (`mvn -Pparity verify`):
  differential oracle for numerics.
- `scripts/verify-examples.py`: per-example physics-plausibility assertions.
- `frontend/test/crossLayerContract.test.ts` and `contractCrossCheck.test.ts`:
  cross-layer contract checks (component IDs, named parameters, FEM fixtures).
- `frontend/test/WireRouter.fuzz.test.ts`: seeded fuzz test.
- Skills: `.agents/skills/pre-handoff-review` (fresh-context adversarial diff
  review), `systematic-code-review`, `example-verification`.

## 4. Gap analysis and implemented status

| Gap | Evidence / action | Status |
|---|---|---|
| Deprecation warnings hidden | Removed `-deprecation,-removal` suppression from `backend/gecko-simulation-core/pom.xml`; compile has no deprecation warnings | Done |
| Frontend lint not in main CI | Added `npm run lint` to `ci.yml` frontend job | Done |
| No deterministic quality ratchet | Added `scripts/quality-audit.py`, `quality/baseline.json`, `quality/allowlist.json`, `quality/findings.json` | Done |
| Unfinished/stub inventory | All baseline high+medium findings triaged (2 high + 40 medium; see section 9) | Done |
| No dependency freshness automation | `.github/dependabot.yml` covers npm, Maven, Cargo, pip (`/` and `/docs`), GitHub Actions; `npm audit --audit-level=high` is clean (0 high/critical vulnerabilities; 5 moderate dev-only advisories under Stryker) and now blocking in CI | Done |
| Docs link/nav drift check | `scripts/check-docs.py` now flags links escaping `docs/`; all 6 pages added to nav; docs-check fails on any finding | Done |
| Coverage gate too weak / absent | JaCoCo enabled in core/REST/MCP with instruction+branch thresholds; frontend coverage thresholds enforced in CI | Done |
| No mutation testing | PIT core, StrykerJS frontend (3 focused modules, break 70), and cargo-mutants Rust (`gecko-engine`) verified and scheduled weekly via `mutation.yml` | Done |
| `mkdocs build` not strict | `docs.yml` now runs `mkdocs build --strict`; out-of-docs link fixed | Done |
| Parity harness opt-in only | Blocked: legacy classic GUI JAR absent; golden CSVs evaluated and are historical summary snapshots, not a drop-in CI replacement (documented in `docs/architecture/PARITY_HARNESS.md`) | Blocked |
| MCP compiler lint coverage | Added `-Xlint` compiler args to `gecko-mcp/pom.xml`; fixed 2 dangling Javadoc warnings; compile clean | Done |

## 5. Artifacts

- `scripts/quality-audit.py`: deterministic scan over `backend`, `frontend/src`,
  `frontend/test`, `geckopy`, `scripts`, `tests`, `desktop`.
  Detects TODO/FIXME/HACK/XXX, unsupported-operation/unimplemented markers,
  placeholder strings, empty catch/except blocks, TS type escapes, and lint
  suppressions. Supports inline `ALLOWED:` markers and
  `quality/allowlist.json` entries (with reason and optional expiry).
- `quality/baseline.json`: count-based ratchet keyed by stable finding ID
  (`kind + path + normalized snippet`). Line moves do not churn IDs; a new
  occurrence of an existing duplicate finding increases its count and fails.
- `quality/findings.json`: triage ledger with `openFindings`,
  `falsePositives`, and `acceptedRisks`.
- `quality/allowlist.json`: cross-cutting intentional suppressions (prefer inline
  `ALLOWED:` for one-offs; set an expiry date).
- `scripts/check-docs.py`: validates MkDocs nav targets and relative Markdown
  links.
- `.github/dependabot.yml`: weekly dependency update PRs.
- `.github/workflows/docs-check.yml`: docs check on docs changes/PRs.
- `.github/workflows/mutation.yml`: weekly/manual PIT (core), StrykerJS
  (frontend), and cargo-mutants (`gecko-engine`) mutation gates.
- `.github/workflows/ci.yml`: added frontend lint, blocking `npm audit`, and a
  `quality` job that runs the baseline ratchet and uploads the JSON report.

## 6. How to run

```powershell
# Deterministic audit (ratchet; fails on new medium+ findings)
python scripts/quality-audit.py --baseline quality/baseline.json --fail-on medium --output quality/audit-report.json

# Refresh baseline after fixing or intentionally accepting findings
python scripts/quality-audit.py --baseline quality/baseline.json --write-baseline

# Docs nav, relative links, and strict build
python scripts/check-docs.py --fail-on all
python -m mkdocs build --strict

# Full mechanical gate
powershell -ExecutionPolicy Bypass -File scripts/verify-all.ps1

# Frontend lint
npm --prefix frontend run lint

# Coverage gates (frontend statements/branches/functions/lines and backend JaCoCo)
npm --prefix frontend run test:coverage
mvn verify -pl backend/gecko-simulation-core,backend/gecko-rest-api,backend/gecko-mcp -am

# If a local server holds target/gecko-rest-api.jar, run the REST coverage check without packaging
mvn -pl backend/gecko-rest-api test org.jacoco:jacoco-maven-plugin:0.8.16:check@check

# Opt-in mutation testing (PIT core + StrykerJS frontend + cargo-mutants Rust)
mvn -Pmutation -pl backend/gecko-simulation-core test-compile org.pitest:pitest-maven:mutationCoverage
npm --prefix frontend run test:mutation
cargo mutants --manifest-path desktop/engine/Cargo.toml --no-config --jobs 4 --timeout 60

# Opt-in benchmark suite (JUnit @Tag("bench"); excluded from default mvn test)
mvn -o test -Pbench -pl backend/gecko-simulation-core

# Opt-in static analysis (report-only, offline-verified: PMD 3.28.0 + Checkstyle 3.6.0;
# SpotBugs 4.10.4.1 omitted until plexus-resources:1.4.0 and checker-qual:4.2.2 are cached)
mvn -o verify -Pstatic-analysis -pl backend/gecko-simulation-core -DskipTests -Djacoco.skip=true
```

## 7. Ratchet workflow

1. Run the audit. New findings at or above `--fail-on` fail the run.
2. Triage each finding:
   - real bug or unfinished implementation: write a failing test, fix, and add
     the regression rule;
   - intentional pattern: add inline `// ALLOWED: <reason>` (preferred) or an
     entry in `quality/allowlist.json` with `reason` and `expires`;
   - false positive: record in `quality/findings.json` under `falsePositives`
     and tighten the detector.
3. Record confirmed findings in `quality/findings.json` with evidence and status.
4. Run `--write-baseline` after fixes to lower the baseline. Do not widen the
   baseline to silence new findings without a ledger decision.

## 8. Triage protocol

Finding shape: `{id, kind, severity, path, line, snippet, evidence, reproducer,
status, owner, notes, resolution}`.

Severity order: `critical` (wrong physics, data loss, security, crash),
`high` (broken cross-layer contract or clearly unfinished public behavior),
`medium` (swallowed errors, type escapes, ambiguous stubs), `low` (inventory
signals such as suppressions and TODOs).

Semantic review is a separate layer: use a fresh-context finder over a coherent
slice (solver/numerics, parser/serialization, REST/MCP, frontend simulation
state, desktop bridge, docs examples), then a separate verifier that reads the
code or runs a reproducer. The existing `pre-handoff-review` skill supplies the
adversarial review template.

## 9. Current state and triage log

Baseline: 231 findings, 0 new, 0 high, 50 medium, 181 low. CI ratchet runs
`--fail-on medium`.

- `AUD-0001` (high, `UserParameterCoreImpl.java:95`): **fixed**.
  Supported types are documented as Double/Integer/Boolean/String. The class now
  rejects unsupported type classes fail-fast in the constructor with
  `IllegalArgumentException`; the unreachable read-path guard uses
  `IllegalStateException`. Added `UserParameterCoreImplTest` covering all
  supported types and unsupported-type rejection.
- `AUD-0002` (high, `DataContainerSimple.java:191`): **accepted-risk**.
  Intentional API limitation: the container stores 2D time-series data and has
  no flat `float[]` representation; no production caller uses `getDataArray()`.
  Clarified the `AbstractDataContainer` Javadoc and exception message, marked
  the throw with an inline `ALLOWED:` reason, and annotated `getDataArray()`
  with `@Deprecated(forRemoval = true)` across `AbstractDataContainer`,
  `DataContainerGlobal`, and `DataContainerSimple`.
- `AUD-0003` (medium group, 40 findings): **intentional patterns documented**.
  All 35 empty catch blocks and 5 empty except blocks were reviewed as
  intentional lenient-parsing, best-effort-cleanup, or fire-and-forget UI sync
  paths and annotated with inline `ALLOWED:` reasons; no behavior changed.
- `AUD-0004` (low inventory, 181 findings): **accepted-risk**.
  Reviewed: 168 `@SuppressWarnings("unchecked")` (134 test, 34 MCP main) cover
  typed casts from untyped JSON/Map payloads; 4 `@SuppressWarnings("removal")`
  suppress expected compiler warnings on the deprecated `getDataArray()`
  overrides/tests; 4 `@SuppressFBWarnings` carry justifications; 1 `noqa` has a
  reason; 4 `@ts-expect-error` explain dynamic node imports. Retained in
  baseline (recorded in `quality/findings.json` under `acceptedRisks`). The 17
  previously unbaselined low findings were triaged:
  `scripts/check-ci.py:687` (`# type: ignore[arg-type]`) was removed via
  explicit POSIX/Windows `subprocess.Popen` calls, and the remaining 16
  (`14 @SuppressWarnings("unchecked")` in `gecko-mcp` and
  `2 @ts-expect-error` dynamic node imports in `ScopeViewTab.test.tsx`) were
  added to the baseline as accepted inventory.
- `AUD-0005` (medium inventory, 51 findings): **accepted-risk**.
  Hardened empty-catch detection surfaced 51 pre-existing comment-only empty
  catch blocks (10 Java, 41 TS/TSX). Baselined so CI can ratchet `--fail-on medium`
  for all new empty catches without touching unrelated files in this pass.

Baseline composition: 51 medium comment-only empty catches, 175 low lint
suppressions, and 4 low TS type escapes.

Docs: 0 broken/out-of-docs links and 0 not-in-nav pages; `mkdocs build --strict`
passes. MCP compilation has 0 javac warnings after enabling `-Xlint` (dangling
Javadocs moved to `applyPatch` and converted to record comments).

Mutation gate (PIT, `ComponentNamedParams` + `AdaptiveStepController` +
`NonlinearConvergenceController` + `InitialConditionSolver`): 358 mutations, 346
killed (97%), 1 no-coverage, test strength 97%, line coverage 98% in ~30s
(thresholds mutation 94 / line 95). Added `ComponentNamedParamsTest` (21 focused
tests) and strengthened solver tests (12 focused tests now cover
`InitialConditionSolver` paths, raising it from 19% to the suite baseline).
`targetTests` is pinned to focused unit tests; broad `gecko.core.*Test` made PIT
take many minutes, so future expansion must keep explicit test classes.

Frontend mutation gate (StrykerJS, `valueStep.ts` + `viewWindow.ts` +
`simSteps.ts`): 197 mutants, 157 killed (80.20%), 1 timeout, 36 survived, 3 no
coverage in ~75s; break threshold 70. Stryker's transitive `minimatch` and
`qs` (via `typed-rest-client`) carry 5 moderate dev-only advisories (0
high/critical); `npm audit --audit-level=high` remains clean/blocking.

Rust mutation gate (cargo-mutants, `gecko-engine`): 43 mutants, 39 caught, 4
unviable, 0 missed in ~64s. Added ready-origin, platform-binary-name, and
kill/drop child-reaping tests to close the initial four misses.

Semantic slice reviews (2026-12-25): REST examples/file handling and analysis
reference resolution. Findings recorded in `quality/findings.json`: fixed
AUD-0006..AUD-0009 (example ID/filename collision, corrupt-manifest data loss,
delete-failure ordering, Content-Disposition escaping), AUD-0010..AUD-0013
(shared native-library cleanup, upload/replace/delete/eviction races), and
AUD-0015 (server-side analysis references now derive sampleRate and honor
startTime/endTime); accepted-risk AUD-0014 (best-effort empty content for
unreadable example files). No open findings remain. REST E2E tests now use a
`RestTestClientTemplate` adapter over `@AutoConfigureRestTestClient`; the
deprecated `TestRestTemplate` usage was removed and test compilation is
deprecation-warning-free.

Coverage gates: core INSTRUCTION >= 0.82 and BRANCH >= 0.65 (measured
0.858/0.689); REST API >= 0.75/0.57 (0.789/0.603); MCP >= 0.80/0.60
(0.840/0.631); frontend statements >= 72, branches >= 65, functions >= 67,
lines >= 74 (75.67/68.55/70.96/77.41).

Contract completeness note: cross-layer contract checks already run in CI via
the existing frontend contract tests; extend those tests instead of adding a
second Python contract matrix that could drift.

## 10. Status of the roadmap

Finite roadmap items are complete. Remaining work is ongoing maintenance plus
one externally blocked item:

Ongoing:
1. Expand mutation gates (PIT solver/parser classes, StrykerJS modules,
   cargo-mutants packages) using focused tests and bounded runtime; keep the
   94/95 and 70 thresholds ratcheting upward.
2. Run weekly semantic slice reviews using the `pre-handoff-review` skill and
   record confirmed findings in `quality/findings.json`.
3. Review incoming Dependabot PRs and keep the now-blocking `npm audit` green.

Blocked:
- The live parity harness requires the archived classic Swing reference JAR
  (`src/modules/gecko-gui/target/gecko-1.0-jar-with-dependencies.jar`). Golden
  CSV fallback was evaluated and rejected as a drop-in replacement (historical
  summary snapshots, scope-channel mapping, older metric behavior); see
  `docs/architecture/PARITY_HARNESS.md`. Regular CI continues to enforce the
  headless physics gate via `scripts/verify-examples.py`.

## 11. Metrics

Track over time: unresolved high findings, baseline size and count by severity,
new-finding rate per PR, mutation score, coverage thresholds, docs drift/broken
links, deprecated-API count, dependency update age, suppression count, and audit
false-positive rate.

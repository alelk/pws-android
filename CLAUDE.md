# CLAUDE.md — pws-android

> **Canonical agent guide is [`AGENTS.md`](AGENTS.md).** Read it first — everything below is
> Claude-Code-specific glue.
> Auto-loaded every session by Claude Code. Keep tight.

---

## Claude-specific reminders

### Skills (shared with `pws-core` via `.claude/skills/`)

This repo carries a copy of the `pws-core` skill catalogue. Invoke via the `Skill` tool:

| Skill                        | Apply when                                                        |
|------------------------------|-------------------------------------------------------------------|
| `kotlin-project-layout`      | Root Gradle layout, `app.version`, version catalog, sandbox gate  |
| `kmp-architecture`           | Adding KMP-shaped modules / interop                               |
| `kotlin-clean-architecture`  | Auditing layer boundaries, ordered bounded contexts               |
| `kotlin-domain-modeling`     | Domain refactors (lives in `pws-core`)                            |
| `kotlin-testing-strategy`    | What to test and how; fakes, red-first, real-DB tests             |
| `architecture-fitness-tests` | Turning a rule into a test in `./gradlew build` (ratchets)        |
| `room-local-persistence`     | Room / SQLCipher DB as the user's only copy (`:data:db-android`)  |
| `format-locks`               | DataStore keys, persisted enum values, stored formats             |
| `compose-multiplatform-ui`   | UI work that touches `pws-core:features`                          |
| `voyager-navigation`         | Navigation changes (mostly in `pws-core`)                         |
| `ui-wording-discipline`      | One concept = one wording across screens and locales              |
| `ktor-api-contract`          | API/DTO changes (lives in `pws-core`)                             |
| `android-e2e-testing`        | Maestro E2E flows, `e2e/` runner, selectors, release gate         |
| `android-release-build`      | Flavors, signing, R8 keep rules, DEX gate                         |
| `android-store-billing`      | RuStore Pay, entitlement repository, premium gate                 |
| `gradle-release-system`      | GitHub CI, semantic-release, CI hardening, slow-build timings     |
| `doc-first-agentic-workflow` | Plans, stages, executor protocol, close stage                     |
| `agent-orchestrated-step`    | Running a multi-stage plan as an orchestrator with sub-agents     |
| `the-mine-and-locks`         | The silent defect of a step and its locks written first           |
| `hostile-recheck`            | Fresh-context adversarial re-check before closing a step          |

Copies are synced from `engineering-ai-skills` (HEAD `186f189`, 2026-12-08) with
`rsync -a --delete <lib>/docs/ai/skills/<skill>/ .claude/skills/<skill>/` (`.junie/skills` mirrors this set);
`voyager-navigation` is kept although the library removed it (the code is on Voyager, plan F3).

Each skill's `SKILL.md` is the entrypoint. Most apply to `pws-core`; this repo is mostly Android
glue.

### Subagents

- **1–2 targeted lookups** → `Bash` with `grep`/`find` directly.
- **3+ open-ended queries** → spawn `Explore` subagent (protects main context).
- For cross-repo questions, search `../pws-core/` if `grep` here returns nothing.

### Active plans (read first when relevant)

**Current plan (in progress; В1–В7 accepted by default, README §12.3):**
[`2026-12-23_user-data-safety`](docs/ai/plans/2026-12-23_user-data-safety/README.md) — the user's data must not be lost (restore from the
old phone, DB key, legacy DB migration), no personal text in telemetry, small cleanups; steps 17–23. **Steps 17–22 and stage 23.1 (documents)
are done** on `feature/user-data-safety` of both repos (step 17 also alone on `fix/pending-restore`), not pushed; the re-check (23.2)
is done, the owner's device run and CI (23.3) are not; 19.6 goes with a later release. Open items: [findings.md](docs/ai/plans/2026-12-23_user-data-safety/findings.md)
(«Итог») and the owner questions in step-23-close.
**Not run:** Robolectric, CI (Android needs a released pws-core first), Keystore / SQLCipher and everything else on a device, signed release builds (R8 minify of ru and rustore passed) and e2e, Kotlin/Native, `compileKotlin` of pws-v2x after step 22.

**Previous plan:** [`2026-12-22_domain-refactoring`](../pws-core/docs/ai/plans/2026-12-22_domain-refactoring/README.md)
(lives in `pws-core`; pointer: [`docs/ai/plans/2026-12-22_domain-refactoring_plan.md`](docs/ai/plans/2026-12-22_domain-refactoring_plan.md);
review results: [`R1…R29` table](../pws-core/docs/ai/reviews/2026-12-22_domain-review.md) §8).
**Steps 10–16 are done and merged into `next`** (PR #110, released as 3.8.2-rc.1 on pws-core 4.0.0-rc.1). Touched here: `:data:content-delivery` (`catchingFailure`, `DomainError`, `Clock`,
`UpdateInstalledBookUseCaseImpl`), `:app-compose` (`catchingFailure`, ratchet), `:data:db-android` (tests, DAO renames).
**Not run** (sandbox linux-arm64): Robolectric tests of `:data:db-android` / `:app-compose` / `:data:content-delivery` incl. L3 compat
(`NestedTransactionCompatModeTest`) and `CancellationInsideInstallTest`; Kotlin/Native / iOS; release builds (`assemble*Release`, R8) and e2e;
manual check of the mine and backup → delete → restore on a device; pws-server (out of scope). Open owner questions: pws-core plan README §12.
Orchestrator entry: README §7.1, §8.

Previous: [`2026-09-30_architecture-refactoring`](docs/ai/plans/2026-09-30_architecture-refactoring/README.md) — done except
step 08 (deferred, F3).

Other plans in [`docs/ai/plans/`](docs/ai/plans/):

- `2026-09-10_app-optimization-r8_plan.md` — R8 optimization (18% obfuscation / 19% shrinking).
- `2026-10-23_ukrainian-search_plan.md` — поиск по песням: украинский (ґ/є/ї/і, апострофы), санитизация FTS-запроса.

Из прежнего плана библиотеки сборников (файла в репозитории нет) не сделаны T-001/T-002 (команды экспорта в pws-v2x-library-manager) и T-019/T-021.

When the user references "current plan" without a name, default to the user data safety plan.

### Don't waste tokens on

`build/` · `*/build/` · `.gradle/` · `.kotlin/` · `output/` · `*.iml` · `.idea/` ·
`gradle-wrapper.jar` · `app-compose/src/main/res/raw/` ·
`data/db-android/src/test/resources/test-db/`.

### Cross-repo

`../pws-core` is auto-linked as a composite Gradle build. Most logic lives there. If a user reports
an Android symptom that touches features/domain, check both repos.

---

## Everything else

Build commands · flavors · module map · architecture · hard rules · workflows · docs index → *
*[`AGENTS.md`](AGENTS.md)**.

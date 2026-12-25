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

**Current plan:** [`2026-12-24_find-and-open-song`](docs/ai/plans/2026-12-24_find-and-open-song/README.md) — a song is found by its first words and
opens without waiting (search results, search screens, song pager); steps 24–27, almost all code is in `pws-core`. Branch
`feature/find-and-open-song` in both repos: steps 24–26, 27.1, 27.2 and 27.4 are done; acceptance (27.3) is **waiting** for one line, E2E flow 16 on an
emulator. 27.4 fixed what acceptance had found: Home crashed on Android once the history had a song (also in `next`, so nothing goes to the stores without
this fix), two flaky tests of pws-core and `run-compose.sh` (A-1…A-4 in [step-27](docs/ai/plans/2026-12-24_find-and-open-song/step-27-close.md)).
SQLCipher is updated to **4.20.0** (stage 24.7): with 4.18.0 misprints were not corrected on a device. Orchestrator entry: README §7.6, §8.
**Not run:** a phone (incl. opening an old database with 4.20.0 — only an emulator), Robolectric and CI, release builds with R8, e2e outside smoke (smoke: 10 of 11), Kotlin/Native / iOS. Merged into `next` when it is closed, then released together with the data fixes as one version, 3.9.0 (В1).

**Previous plan:** [`2026-12-23_user-data-safety`](docs/ai/plans/2026-12-23_user-data-safety/README.md) — the user's data must not be lost; steps 17–23
are done and merged into `next` of both repos (PR #111, `pws` 4.0.0-rc.2), **not in the stores yet** (3.8.1 there overwrites restored data on every start).
Open: the owner's device run and questions ([step-23-close.md](docs/ai/plans/2026-12-23_user-data-safety/step-23-close.md)), 19.6 with a later release.
**Not run:** Keystore / SQLCipher and everything else on a device, signed release builds (R8 minify of ru and rustore passed), e2e, Kotlin/Native,
`compileKotlin` of pws-v2x after step 22.

**Before it:** [`2026-12-22_domain-refactoring`](../pws-core/docs/ai/plans/2026-12-22_domain-refactoring/README.md)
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

- `2026-09-10_app-optimization-r8_plan.md` — R8 optimization, done (3.7.1).
- `2026-10-23_ukrainian-search_plan.md` — поиск по песням: украинский (ґ/є/ї/і, апострофы), санитизация FTS-запроса.

Из прежнего плана библиотеки сборников (файла в репозитории нет) не сделаны T-001/T-002 (команды экспорта в pws-v2x-library-manager) и T-019/T-021.

When the user references "current plan" without a name, default to the find-and-open-song plan.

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

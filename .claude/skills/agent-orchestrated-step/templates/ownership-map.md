# Sub-agents — the plan's section (template)

Paste into the step plan after the stages. Fill before stage x.1.

```markdown
## Sub-agents

Rules: [agent-orchestrated-step](<skills>/agent-orchestrated-step/SKILL.md) — parallel only for reading
or for disjoint owned files without a build; the brief is a list of files plus the answer form; build
output to a file; shared files only by the orchestrator through requests; re-checkers never see the
notes. Tiers: domain, schema, erasure, audit, security, locks → senior; client, docs, inventories →
junior; re-check → senior in a fresh context.

| Stage | Sub-agents                                                   | Mode                          |
|-------|--------------------------------------------------------------|-------------------------------|
| NN.0  | 4 × read: <inventory A>; <inventory B>; <readers of X>; <jobs> | parallel, read                |
| NN.1  | 2 × write: locks of <promise A>; locks of <promise B>        | parallel, own files, no build |
| NN.2  | 1 × server (<what>); then 1 × client                         | sequential                    |
| NN.3  | none — main agent (<the boundary everything rests on>)       | main agent                    |
| NN.4  | 1 × mechanics: callers of renamed <contract>                 | after the contract change     |
| NN.N  | 2 × re-check: lens A, lens B                                 | fresh context, parallel       |

### Ownership

| Stage | Owns (write)                                   | Reads                                  |
|-------|------------------------------------------------|----------------------------------------|
| NN.2  | `server/transport/audit/**`, `domain/**/audit/**`, `NN.2-*.md` | `inventory.md` §3, `ApiErrorCodes`      |
| NN.2c | `client/**/settings/audit/**`, `i18n/*` (only keys `audit_*`) | `NN.2-*.md` "For the next stage"       |
| NN.3  | `domain/**/consent/**`, `server/infra/**/consent/**`, `NN.3-*.md` | …                                     |

### Shared files (orchestrator only; sub-agents write requests in their notes)

- `db/migration/V001__baseline.sql`, `db/migration/V008__rls.sql`
- `api-surface.txt`, `wire-vocabulary.txt`
- `ApiErrorCodes.kt`, `ValidationReasons.kt`, `<Context>Dtos.kt`
- DI modules: `di/*Module.kt`; route registration `Routing.kt`
- `gradle/libs.versions.toml`, lockfiles, `CHANGELOG.md`

Request format in notes:
`Request (shared): <file> — <exact change> — because <one line>.`

Stages NN.2, NN.3 may run in parallel only if their "Owns" columns are disjoint and neither builds;
the merged build is the orchestrator's.
```

## The ownership file for the commit check

One glob per line; `#` comments; a leading `@` marks a shared file the orchestrator changed in this
stage on a request (allowed in the commit, listed in the output).

```text
# build/owned-NN.2.txt
server/transport/src/main/kotlin/io/github/myorg/myapp/transport/audit/*
domain/src/commonMain/kotlin/io/github/myorg/myapp/domain/*/audit/*
server/transport/src/test/kotlin/io/github/myorg/myapp/transport/audit/*
docs/70-development/plans/step-NN/NN.2-*.md
@db/migration/V001__baseline.sql
@server/transport/src/test/resources/api-surface.txt
```

Bash `[[ path == glob ]]` matching is used: `*` also matches `/`, so `dir/*` covers the subtree.

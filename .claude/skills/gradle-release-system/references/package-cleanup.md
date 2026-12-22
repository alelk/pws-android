# Package Cleanup Workflow (`backend-library`, `docker-app`)

A manual `workflow_dispatch` workflow that deletes old package versions from GitHub Packages:

| Profile           | Template                                    | Registry / package type             | What is deleted                                                      |
|-------------------|---------------------------------------------|-------------------------------------|----------------------------------------------------------------------|
| `backend-library` | `templates/backend-library/cleanup-packages.yml` | GitHub Packages, `maven`            | Old pre-release versions; optionally old releases                    |
| `docker-app`      | `templates/docker-app/cleanup-packages.yml`      | GHCR, `container` (one package per image) | Old pre-release and optionally release tags, orphaned untagged manifests |

Run it via **Actions → Cleanup Old Package Versions → Run workflow**. **Always `dry_run: true` first**
(the default) and read the report before the real run.

## Inputs

| Input                  | Default                      | Profile  | Description                                                                              |
|------------------------|------------------------------|----------|------------------------------------------------------------------------------------------|
| `package_names`        | empty → `DEFAULT_PACKAGES`   | docker   | Comma-separated GHCR package names (one per image)                                       |
| `min_versions_to_keep` | `5` (maven) / `3` (docker)   | both     | Newest **pre-releases** (by semver) to keep per package                                  |
| `min_releases_to_keep` | empty → releases are kept    | both     | Newest **releases** (by semver, ≥ 1) to keep; older ones are deleted. Empty = never delete a release |
| `ignore_versions`      | —                            | both     | Regex for versions/tags that are never deleted (e.g. `^v?1\.2\.`)                        |
| `delete_untagged`      | `true`                       | docker   | Delete untagged versions (orphaned per-platform manifests) not referenced by a kept tag  |
| `dry_run`              | `true`                       | both     | Print the plan and the report only — no deletions                                        |

## Best practices (rules of both templates)

### Safety

- **Rank by semantic version, never by build date.** Rebuilding or re-publishing an old tag changes
  `created_at` and would make it "the newest". Pre-release identifiers compare per SemVer
  (`rc.2 < rc.10`, numeric < alphanumeric).
- **Releases are never deleted by default.** Pruning releases is opt-in (`min_releases_to_keep ≥ 1`).
  `min_versions_to_keep` may be `0`; `min_releases_to_keep` may not (empty ≠ 0).
- **Pins — never deleted, never consume a "keep" slot:** a version matching `ignore_versions`; a
  version whose name/tag is not recognised as semver (`unknown`); *(docker)* a version carrying a
  moving tag (`latest`, `stable`, `edge`, `nightly`, `latest-<variant>`) — the moving tag never
  makes a version a release/pre-release by itself.
- ***(docker)* attestation tags** (`sha256-<digest>.sig/.att/.sbom` from cosign/buildx) are neither
  releases nor deletable on their own.
- ***(docker)* image variants are ONE release.** `v1.2.3`, `1.2.3` and `v1.2.3-<variant>` (GPU/arch
  builds) share a release key; they are kept or deleted together and count as one slot
  (`VARIANT_RE` — customise).
- **Refuse to delete everything.** If the plan would remove every (tagged) version of a package, the
  run fails for that package — wrong inputs or a mis-detected tag scheme.
- ***(docker)* untagged versions — fail-closed.** A multi-arch image is an index plus per-platform
  child manifests that appear as *untagged* versions. They are deleted only if (1) the manifests of
  all **kept** tagged versions were fetched from the registry (`ghcr.io/v2`) and the version's digest
  is not among their blobs/children, and (2) the version is older than a **grace period (6 h)** —
  a concurrent publish pushes children before the tag. If the kept manifests cannot be inspected,
  untagged cleanup is skipped with a warning, not guessed.
- ***(docker)* delete order:** tagged versions first, then orphaned untagged children.
- **Idempotent deletes:** a `404` on delete means "already gone" and is not a failure.
- **Retry with backoff** on `429`, rate-limited `403` (honour `retry-after` / `x-ratelimit-reset`) and
  `5xx`; anything else fails at once. A small pause (`250 ms`) between deletes.
- **One package failing does not stop the others;** the run still ends red and the summary lists
  `FAILED: <reason>` for it. A partially failed deletion also fails the run.

### Hardening

- `permissions: {}` at the top; only the cleanup job gets `packages: write`.
- Action pinned to a commit SHA (`actions/github-script@<sha> # vX.Y.Z`).
- `concurrency: { group: cleanup-packages, cancel-in-progress: false }`, `timeout-minutes: 30`.
- **Inputs go through `env:`**, never `${{ inputs.* }}` interpolated into `script:` (code
  injection) and never `Number(${{ inputs.x }})` (an empty string becomes `0`).
- **Strict validation:** `/^\d+$/` for counts (no `Number('') === 0`, no `Number('0x10') === 16`),
  `/^[1-9]\d*$/` for `min_releases_to_keep`, package names `/^[a-z0-9][a-z0-9._-]*$/`, the ignore
  regex compiled in `try/catch` with a readable `setFailed`.
- Registry token (docker): bearer from `ghcr.io/token`, refreshed once on `401`; `fetch` with
  `AbortSignal.timeout(30000)`; manifests cached per digest.

## Report (what the run prints)

The report is a first-class output: the owner decides about the real run from it. Print it in **two
places** — the log (complete) and the **job summary** (compact, `core.summary`).

**Log, in this order:**

1. **Header block** — all effective inputs (packages, keep counts, ignore pattern, untagged, dry run).
2. **Per package** (`####` banner): counts found (`N versions: x tagged, y untagged`).
3. **Ranking** — releases and pre-releases newest-first, each marked `(delete)` if it falls out of the
   keep window — so the cut-off is visible, not just the victims.
4. **Pinned versions** — each with the tags and the *reason* (`ignore`, `moving`, `unknown`).
5. **Plan** — the versions to delete as `[tags]  <digest/name>  created: <date>`; untagged as
   `(untagged)  <digest>  created: <date>`, plus how many untagged were left alone because they are
   younger than the grace period, or why untagged cleanup was skipped.
6. **Deleting…** — one line per version: `✗ deleted`, `✓ already gone`, `✗ FAILED … <reason>`.
7. ***(docker)* Freed size** — `Would free: 1.23 GiB (N bytes)` in a dry run, `Freed: …` otherwise.
   Computed from the registry manifests: sum of the blobs (manifests, configs, layers) of the
   deleted versions that **no kept version references** (shared layers are not counted). If it cannot
   be computed, print `Freed size: unknown (<reason>)` — never a made-up number.
8. **Totals** — `Dry run complete. Would delete N version(s). No changes made.` or
   `Done. Deleted X / N version(s).`; and `Would free / Freed in total: …`.

**Job summary:** a heading `… cleanup (dry run)` and a table, one row per package, with a `Total` row:

| Package | Kept tagged | To delete / Deleted | Would free / Freed |
|---------|-------------|---------------------|--------------------|

(maven: `Package | Versions | To delete / Deleted`). A failed package is a row with `FAILED: <reason ≤ 200 chars>`.
After the table, one collapsible `<details>` per package with the plan lines, **capped at 300 lines**
(`… and N more`; the full list is always in the log). Rules for the summary code:

- every cell and every line goes through `escapeHtml` (tags and registry strings are untrusted);
- the label flips with the mode: `To delete`/`Deleted`, `Would free`/`Freed`;
- writing the summary is wrapped in `try/catch` → `core.warning` — a report problem never turns a
  successful cleanup red and never hides the cleanup's own result.

## Token requirements

| Scenario                                          | Token                                                                         |
|---------------------------------------------------|-------------------------------------------------------------------------------|
| Packages published from *this* repository         | `GITHUB_TOKEN` (default) with `packages: write` on the job                    |
| Packages published from *another* repository      | PAT with `read:packages` + `delete:packages`, stored as `PACKAGES_PAT` secret |

`secrets.PACKAGES_PAT || secrets.GITHUB_TOKEN` — the PAT takes priority when set.
`GITHUB_TOKEN` can only delete packages linked to the *current* repository; cross-repo deletes
return `404 Not Found` — use the PAT path. *(docker)* The same token is exchanged for a registry
bearer token to read manifests (size report and untagged protection); without registry access the
run degrades to "untagged skipped, size unknown", it does not delete blindly.

The API is addressed as a **user** first and falls back to an **organisation** (a `404` for the
user means "try the org"); delete uses the same owner kind that listing succeeded with.

## Customisation

- *(maven)* `PKG_PREFIX` — the project's Maven group prefix; only packages linked to this repo and
  starting with it are touched. No match → the run **fails** (misconfiguration), it does not report
  success on zero packages.
- *(docker)* `DEFAULT_PACKAGES` — the GHCR package names of the project's images; `VARIANT_RE` —
  image-variant suffixes (use `(?!)` if there are none); `MOVING_TAG_RE` — extra floating tags.
- Pre-release identifiers: `PRERELEASE_ID_RE` (`rc|alpha|beta|snapshot|dev|preview`); add the
  project's own. A tag outside the recognised scheme is **protected**, not deleted.
- Cadence is manual by design. If automated, keep `dry_run` default `true` for `workflow_dispatch`
  and add a `schedule:` trigger only with explicit, conservative `min_*` values.

## Verifying the workflow (before the first real run)

1. Dry run: the ranking shows the intended cut-off, pins are listed with reasons, no `FAILED` rows.
2. Check that the version you expect to be the newest is not in the `(delete)` list, even if an
   older one was rebuilt more recently.
3. *(docker)* The `Protected N blob/manifest digest(s)` line appears (registry access works) and
   `Would free` is not `unknown`.
4. Real run on one package first (`package_names`), then the rest.

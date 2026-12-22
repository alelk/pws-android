# Safe mode — export-first recovery instead of recreate

## The most destructive line in a client app

```kotlin
// on any open failure
context.deleteDatabase(name); open()      // or fallbackToDestructiveMigration()
```

On a server the database is one copy among dumps, replicas and the deploy's "before" snapshot. In a
client app with no server the file in `files/` **is** the data; "recreate on failure" converts every
transient or fixable problem — a newer file after a sideloaded downgrade, a failed migration, a
half-written WAL after a kill, an identity mismatch from a frozen-schema edit — into permanent loss,
reported to the user as a fresh, empty app. Nothing in the product can undo it.

The rule: **the opening point never deletes, truncates or recreates an existing database file.**
Every failure becomes an outcome; the shell shows a screen with the data file still intact.

## Two failure shapes, two messages

The factory returns a sealed outcome (`DatabaseOpening`), DI maps it to a domain error
(`DatabaseOpenError`), the shell branches:

| Outcome                         | What happened                                                                                                                                                         | Message                                                              | File                                              |
|---------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------|---------------------------------------------------|
| `NewerVersion(file, supported)` | `user_version` in the file is **greater** than this build's schema version: the file was written by a newer build (downgrade, sideload, restored from a newer device) | "This data was saved by a newer version of the app. Update the app." | untouched; no snapshot taken (nothing to migrate) |
| `Unreadable(diagnostic)`        | the file is not a database, is corrupt, fails the identity check, or the migration failed (file already restored from the snapshot)                                   | "The data file cannot be read."                                      | untouched (or restored byte for byte)             |

Do not collapse them. A `NewerVersion` shown as "corrupted" sends the user to reinstall, which
deletes a perfectly good file; the same confusion on the backup-file side is the
"unknown enum = update the app, not corrupted" rule of
[`backup-restore-drill`](../../backup-restore-drill/SKILL.md).

## The screen: exactly two essential actions

Safe mode runs **without the DI graph** — there is no database, so there are no repositories,
settings or use-cases; the screen is driven by a small controller over directories only
([`SafeModeFiles.kt`](../templates/shell/SafeModeFiles.kt)):

1. **Save the data file.** Package `<name>.db`, `<name>.db-wal`, `<name>.db-shm` exactly as they are
   into a ZIP (streamed to a temp file in the cache, never read into memory) and hand it to the
   system "Save as" dialog. The user now owns a copy they can keep, move to another device, or send
   to support — before anything else is attempted. Without the journal files the main file can be
   missing the last transactions, so always the set.
2. **Try again.** Re-run the *same* opening path, in process. Succeeds after: the user updated to
   a build that understands the newer version; the user (or support) replaced the file from a
   known-good copy; a transient I/O problem passed. On success the app continues to its normal UI
   **without recreating the activity or restarting the process**: the activity observes the graph
   state (`Opening | Ready | Failed`) and swaps the composable; the controller just calls
   `graph.retry()` and waits for the state to leave `Opening`
   ([`AppGraph.kt`](../templates/shell/AppGraph.kt)).

Two optional actions that earn their place when the app has the material:

3. **Save the latest backup** — the newest user-facing backup file in the private directory (a
   snapshot directory is **not** offered here: it is service-only).
4. **Send a report** (only for `Unreadable`) — the diagnostics bundle (log, stats, last crash
   report), **never the database file**, which is personal data; the user shares it through the
   system share sheet, nothing is sent automatically.

Nothing on this screen writes to the database file. The screen states which case it is, the app
version, and the date of the latest backup if there is one, so a support conversation starts with
facts.

## The graph state machine

`AppGraph` wraps the opening in a process-scoped automaton:

```
start()  : Opening ──open()──► Ready(graph)        (terminal; once per process)
                    └─────────► Failed(error)      → safe mode
retry()  : Failed ─────────────► Opening ──open()──► Ready | Failed
```

- Opening runs off the main thread (one `appScope` on `IO`); the activity shows a splash while
  `Opening`. Cold start never reads the disk on the main thread.
- Entry points without a screen — background worker, widget, deep link, notification action —
  call `awaitReady()` and **do nothing** when it returns `null`. A worker that opens its own
  database handle "because the graph is not ready" is a second opener and defeats everything above.
- `start()` twice, or `retry()` while `Opening` / after `Ready`, is a no-op — exactly one open at a
  time, pinned by a JVM test of the automaton without Android or a database.
- An *exception* out of `open()` (a programmer error assembling the graph) also lands in `Failed`,
  with the exception rethrown to the scope's handler: a splash that hangs forever is the other way
  to lose the user.

## Proving it

- JVM: `PreMigrationSnapshotTest` cases 2–4 (file bytes unchanged in every failure shape);
  `AppGraphTest` for the automaton.
- Device, once per release that touches the schema or the shell
  ([checklist](../checklists/local-db-checklist.md)): a file with `user_version = 7` shows the
  "needs a newer version" message and the file is untouched; a garbage file shows "cannot be read",
  "Save the data file" produces a ZIP with three entries, and "Try again" after replacing the file
  with a good one opens the app without the activity being recreated.

Evidence: a device verification checklist with exactly these two scenarios and these two actions;
the shell's safe-mode controller (save data file as ZIP of db + `-wal` + `-shm`, save latest backup,
send report, retry via the graph) and a JVM-tested `Opening/Ready/Failed` automaton.

# Empty guards: floors, beacons, neighbour, skeleton

A lock that asserts **absence** ("no row left", "no file names the port", "no unaudited route", "no
`discover*` returns the deleting tenant") passes on an empty walk. A wrong source root, a renamed
schema, a fixture that seeded nothing, a filter that matches nothing — all green. Every such lock
gets an empty guard.

## Floors

Count what the walk saw, **before** the assertion, and require it to be at least a floor:

| Lock walks | Floor on |
|---|---|
| the catalogue (`pg_catalog`) | tables, columns of the type, matches **before** the action |
| the source tree | main sources found; each allowed root present; each expected writer found |
| the live routing tree | routes of each auth kind; routes in the bucket the rule is about |
| reflection over a port | number of `discover*` functions |
| a fixture | rows seeded per table of interest |

Where floors come from: the **inventory stage (x.0)** counts today's numbers; the floor is set
somewhat below (53 tables → floor 50; 191 `uuid` columns → 120; 252 matches before erasure → 200;
15 `discover*` → 15 exactly when a silent drop matters). The guard prints the numbers in its output
(`lock 1: tables=53 uuidColumns=191 matchesBefore=252`) and the stage notes copy them.

Exact counts vs floors: pin the exact number when a silent drop would matter and growth is rare
(closed lists, the number of `discover*`); use a floor when the set grows with every step (tables,
sources). A ratchet compares by exact equality and fails on both new and vanished items
([`architecture-fitness-tests`](../../architecture-fitness-tests/references/principles.md)).

"Not vacuous" also means **every allowed actor was seen**: a scan that allows the transport, the
adapter and the operator to name a port also asserts that each of them does.

## Beacons

Ids are easy to census (every `uuid` column). Words are not: a dependant's sentence can survive in a
JSON log of a model call, a review's strengths list, a summary, a reply under a row that stays. To
make their absence observable:

1. Plant a **unique beacon** (`beacon-<uuid>`) at the start of every personal text the fixture
   writes for the subject, one distinct phrase per column after it (so a hit names the column).
2. Seed the stored shape (JSON as persisted, golden-sample form) so the production code's paths
   find it.
3. Guard: **before** the action, the beacon is found in ≥ N rows of ≥ M tables (reference project:
   18 rows in 13 columns of 10 tables, floor ≥ 12 rows in ≥ 8 tables).
4. Lock: **after**, a superuser `LIKE '%beacon-<uuid>%'` over every text, varchar, json, jsonb and
   array column of the catalogue returns nothing.

SQL and fixture shape → [`tenant-data-lifecycle` erasure census](../../tenant-data-lifecycle/references/erasure-census.md).
Beacons work beyond erasure: a value that must not leave the perimeter (planted in every field the
outbound gateway sees), a secret that must not reach logs (planted, then grep the captured log).

## Neighbour and skeleton

An absence lock that deletes too much is still green. Two companions:

- **Neighbour** — a second subject (sibling member, other tenant) seeded identically with its own
  beacon/ids; every count before == after.
- **Skeleton** — what must stay when the subject's content goes (facts, ledger rows, acceptance
  steps, replies whose words are blanked): counted per table before and after, equal.

## Where the numbers live

- In the test output (one line per guard).
- In the x.1 notes (the inventory numbers and the measured ones).
- In the close stage's acceptance ("floors met: …").

When a later step grows the catalogue, the census grows by itself; if a floor becomes trivially
true (the catalogue doubled), raise it in that step's notes.

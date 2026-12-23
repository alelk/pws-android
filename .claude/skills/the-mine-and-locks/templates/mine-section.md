<!--
TEMPLATE — the "mine" section of a step plan (full form). Write it in the project's working language;
keep test and code identifiers in English. The short form for a small step is one sentence: the defect
and the test that proves its absence. Remove these comments.
-->

## The mine to defuse first

**<The defect in the user's words, as a title>.** Profile: the build is green, the test
"<the obvious test the executor will write>" is green, <the screen / count / response that looks
right> — and <the one thing the step exists for> is missing.

**Why nothing here would catch it.** <The structural blind spot, with file:line: fakes without
transactions; counting under the tenant's own RLS context; refusal-only tests; walking the plan's
list instead of the catalogue; a check at one door only.>

**Ways to break it** (each a diff an executor could plausibly write):

1. <Implementation: where the natural code puts it, and why that ships the mine.>
2. <Omission: what is easy to leave out because nothing reminds you.>
3. <Future change: what tomorrow's table / route / query will bypass.>
4. <Two exits / edge: a door that refuses for two reasons, only one of which is the event.>
5. <Executor behaviour or out-of-process: "fixing" a red lock by its expectation; the browser; the operator shell.>

**Locks** (written in NN.1 against today's code; demanding ones `PENDING(NN.k)` until stage NN.k;
each proven red by meaning, one line per lock in the stage notes):

| # | Test (name / file) | Type | Catches ways | Pair | Floor / beacon | Kind | Red proof (the break) |
|---|---|---|---|---|---|---|---|
| 1 | `<RefusalRowsTest>` | route + real DB | 1, 4 | success leaves one row | 3 doors walked | demanding, `PENDING(NN.2)` | move the write into the use-case |
| 2 | `<SurfaceMarkerTest>` | live routing tree, closed list | 2 | — | ≥ N routes seen | demanding | add a kind, wrap nothing |
| 3 | `<PortCallersTest>` | source scan | 1 | each allowed writer found | ≥ 500 sources | demanding | name the port in a use-case |
| 4 | `<CommandsJournaledTest>` | real DB, parsed dispatcher | 5 | — | commands parsed ≥ N | demanding | remove the write from one command |
| 5 | `<NeverBlocksTest>` | fault injection (DB trigger) | — | live dependency writes | 3 doors | demanding | write without `try` → 500 |

<!-- Every way number appears in "Catches ways" at least once. A preserving lock (green today, must
survive the change) is marked "preserving" in Kind and is never PENDING. -->

**Rule of the step:** two tests per protection — "a stranger is refused" and "one's own is not";
every absence lock has its neighbour and, where content goes but facts stay, its skeleton.
Acceptance counts refusals and pairs per stage.

**Manual check:** scenario item <n> — <the one thing only a real browser / stand / shell shows,
with the query or command that proves it>.

**Left to the hostile re-check:** <the lenses for ways not named above — "a second door to the same
capability", "authority from the token", "a race with a background job">.

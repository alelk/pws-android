# Profiling the mine

The mine is not "the hardest part" and not "the biggest risk". It is the defect that will be shipped
**with every check green**, because the codebase is structurally unable to see it. A visible defect
(a crash, a red test, a wrong screen) will be found anyway; the plan spends its first stage on the
invisible one.

## The profile sentence

> *The build is green, the test "<the obvious test>" is green, <a screen / a count / a response> looks
> right — and <the one thing the step exists for> is missing. Why: <the structural blind spot>.*

Three parts, all mandatory:

1. **The obvious test** — the test an executor will naturally write and that will pass. Naming it
   says what *not* to rely on.
2. **The missing thing** — in the user's terms (the thief's three refused attempts are not in the
   journal; the dependant's voice recordings are still on disk; the PIN counter never grows).
3. **Why we are blind** — the mechanism in *this* codebase. Cite file:line where you can. This part
   decides the lock's type.

## The blind-spot catalogue

| Blind spot | What it hides | Lock type that sees it |
|---|---|---|
| Domain tests run on fakes without transactions | anything that depends on commit/rollback (a write that must survive a refusal, a row that must go with it) | use-case through the real transaction runner on a real database |
| Route tests assert the status, not the database | a counter that should grow, a row that should stay or go | route test that reads the row afterwards in a separate transaction |
| Counting under the tenant's own RLS context | everything left after the tenant row is gone (RLS shows nothing) | census as a superuser / `BYPASSRLS` role over the catalogue |
| Tests walk the plan's list of tables/routes | the thing added tomorrow | walk the catalogue (`pg_catalog`, live routing tree, source tree, reflection) |
| Refusal tests only | a protection that refuses everyone | the pair: the rightful caller gets the same answer as before |
| Tests shorter than real use | limits below a cold start, body limits below the largest legal request | budget test counting the real flow's requests; "largest legal request" test |
| A check at one door only | another door to the same capability | capability-ownership scan (who may name the port), "last door" re-check before the side effect |
| The executor fixes red by changing the expectation | the lock dies quietly | plan rule + review of lock diffs; named as a way |
| Assertion of absence over an empty walk | everything (vacuous pass) | floors and beacons ([`beacons-and-floors.md`](beacons-and-floors.md)) |
| Behaviour outside the process (browser, CSP, real provider) | a white screen, a mute microphone | one named manual scenario item |

## Choosing among candidates

Write down three to five candidate defects, then pick the mine by:

- **Invisibility** — would *any* existing test, screen or log show it within a week? If yes, it is a
  risk, not the mine.
- **Irreversibility** — data kept that should be gone, data gone that should be kept, a promise to
  a user broken (a refusal not recorded, a dependant's words sent out). These beat "a wrong number
  on a screen".
- **Structural cause** — the defect follows from how the project is built (a default, a runner, a
  policy), so every executor would hit it, not just a careless one.

The other candidates become **risks** ("risk two", "risk three"), each with the stage that handles
it and its own test. A risk may borrow the mine's techniques (a beacon, a floor); it does not get the
five-ways treatment unless the plan says so.

## Worked profiles (generalised from the reference project)

**A flipped default that silently stopped keeping writes.** The transaction runner used to commit on
a refusal; the step makes it roll back. Four use-cases write first and refuse after (a failed-PIN
counter, a spent AI turn, an audit row of a late model answer, an expired proposal before `409`).
*Blind:* domain tests use a fake runner without transactions; route tests check `423`/`429`/`409`, not
the row. *Cost:* the PIN lockout ladder never triggers. *Locks:* one real-DB test per site, written
**before** the flip (green today, red after a naive flip); an inventory of every runner call
classified read-only / roll-back / must-keep with no "?" left; a named keep-writes runner with a
closed `KNOWN_*` list; a fresh-context re-check of the roll-back class.

**A protection that locked out its own.** Every stage adds a refusal (`429`, `413`, `422`, `403`, AI
off, CSP). *Blind:* "the stranger is refused" is green when everyone is; end-to-end tests are shorter
than a real cold start. *Locks:* a request-budget test of the real cold start (each ≤ a third of the
bucket); the largest legal request through body limit, domain and schema; "AI off means a human, not
a queue"; schema `CHECK` vs domain ceiling by catalogue; the rule "two tests per protection" with an
acceptance count.

**Data that outlived the tenant where no query looks.** *Blind:* erasure tests count rows under the
tenant context, which shows nothing once the tenant row is gone; storage is swept by rows, so a
folder without rows is invisible; account-shaped tables have no tenant column. *Locks:* superuser
census over every `uuid` column of the catalogue with floors, plus the neighbour tenant unchanged;
storage folder first and whole, with a storage failure mid-way; dependants' accounts by membership;
every background `discover*` excludes a deleting tenant (reflection, floor); the stand erases
through the product, not a SQL script.

**A journal that does not remember refusals.** *Blind:* a `Left` rolls the use-case's transaction
back, so a row written next to `ensure` goes with the refusal; half the refusals happen before any
transaction. "After the action there is a row" is green. *Locks:* refusal rows through the route on
a real DB with pairs; the surface column from the live routing tree with closed lists; no use-case
can name the journal port; every operator command journaled or exempt; a failing journal never
changes the answer.

## Anti-patterns

- A mine named after a component ("the audit module") instead of a defect.
- A profile without a cited mechanism — then any test looks like a lock.
- Two mines. Pick one; the other is risk two.
- A mine whose locks are all unit tests on fakes when the blind spot is the fake.

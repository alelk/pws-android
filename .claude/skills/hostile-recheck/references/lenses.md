# Lenses — what to tell the re-checker to look for

A lens is **one property the step promises**, stated as something that can fail in a few concrete
ways. A re-checker with a lens reads the code as an attacker of that property; a re-checker without
one reads it as a code reviewer and returns style remarks.

## Anatomy of a lens

```
Assume the author of <area> was wrong.
Find in the code [and the schema] a place where <property> does not hold:
  <way 1>, <way 2>, <way 3>, <way 4> [, <way 5>].
Separately: <a bypass, or the step's second promise>.
```

- **The property** is the step's promise in one clause: "a security-relevant action or a refusal of
  it leaves a row in the journal"; "nothing of an erased dependant survives the erasure"; "a
  refusal rolls back every write except the named ones".
- **The ways** are concrete mechanisms, not adjectives: "the wrapper is not attached", "the outcome
  is read from the wrong place", "the write is inside the use-case's transaction and rolled back",
  "the actor is taken from the token instead of the database", "the row carries text or an
  address". Each way is a place to look. 4–6 ways; more dilutes.
- **"Separately:"** names one more hunt the main lens does not cover — usually a bypass (a
  neighbouring route or use-case doing the same without the new check) or the step's other promise
  (a consent that must stop data reaching a model; a former owner acting after transfer). In the
  evidence project the "Separately" clause produced the highest-value finding of its re-check twice.

## Where lenses come from

| Source | Turns into |
|--------|-----------|
| The mine's **"five ways to break it"** ([`the-mine-and-locks`](../../the-mine-and-locks/SKILL.md)) | the ways of the main lens — the re-checker looks for a sixth |
| The plan's **named risks** (risk 2, risk 3 …) | a second lens, or the "Separately" clause |
| **Attacker personas** of the last security review (outsider, foreign tenant, insider incl. a *former* member, device holder) | "Separately: as <persona>, …" — the persona with the most new reach in this step |
| **Earlier re-checks' findings** and **deferred owner questions** | a way in the next lens: a class fixed only partly comes back |
| The step's **inventory** (a classification of call sites, columns, routes) | an inventory-refutation re-check |

Choose two lenses when the step has two promises of different shape (a journal and an erasure
boundary): two re-checkers in parallel, each with one lens. One lens per re-checker keeps the
answer focused and the triage simple.

## A catalogue of lenses, with what they found

Generic lenses that paid in the evidence project. Each line: the lens, then a finding it produced
(neutral nouns).

**Refusal leaves no record.** Find the door where an action or *its refusal* writes nothing.
- A device's secret exchange refused a switched-off device and left no row.
- A tenant-settings door was not wrapped at all; revoking an invitation was not wrapped.
- A switched-off dependant's sign-in refusal named nobody: the identifier was resolved through the
  same lookup that refused it. → resolve "for the journal only" with a lookup that ignores status.

**Data outlives erasure.** Find where the erased party's data survives: a column with the id under
another name, a JSON column, a journal with content, a queue, a file outside the party's key prefix,
an in-memory cache. And where the erasure broke a *neighbour's* fact.
- Account deletion switched notification targets off but kept the address/chat id in them.
- An upload with a still-valid access token after the tenant's erasure recreated the file; the row
  failed on the FK, the file stayed forever (bytes written before the row).
- A model call settled after the erasure wrote its audit row and the verdict's words back.
- A retry after a half-way failure could not find the account any more (the link was nulled in the
  first, committed half).

**Access outlives the state.** Between a state change (deactivated, erased, tenant deleting) and the
expiry of what the party holds (access token, device session, link code, queued job), what can it
still do?
- A deactivated admin had 15 minutes to pair a device with a revoked refresh token (400 days of
  access), create a dependant, reset a PIN, invite.
- A shared device acted on behalf of an erased member; an erased member's consent row still opened
  the model.
- A link code issued before the deletion request bound a chat to the deleting tenant.

**Checked at the entry, not at the last door.** A permission checked when a request is accepted but
not when queued work leaves the boundary.
- Withdrawing consent stopped new submissions, but a queued review and follow-up replies still sent
  the dependant's words to the model. → the claim of queued work is the last door; it re-reads the
  permission.

**Authority from the token.** Role, membership or status read from the token where access is given,
taken or decided.
- Decision and settings routes trusted the token's role; a deactivated admin could still decide.
  (The same class was fixed on grant routes three steps earlier and recorded as an owner question
  for the rest — then re-found.)

**One party drains a shared resource.** A budget, a quota or a limiter shared across tenants with a
path that bypasses it.
- A paid speech-recognition route outside the per-tenant budget let one tenant spend the server's
  daily allowance.

**A neighbouring path without the new check (bypass).** Device routes next to member routes; a
second call of the paid port; a second path that creates a member; an import that writes past the
domain's rules.
- An import made a skipped member's personal goal a shared one.
- "Export only mine" carried other members' notes on decisions.

**A change recomputes the past.** A rule edit (assignment, schedule, price) read as of today for
past dates.
- Removing a participant collapsed a per-seat assignment and re-keyed past slots: a second penalty
  row for a slot already settled; a past turn handed to someone else.

**The classification is wrong** (inventory refutation). For each item classified "a refusal may roll
this back", find the write that must survive the refusal: a failed-attempts counter, a lock, a spent
budget, an audit row, a model-call trace, an "attempt happened" mark.
- One of three contested sites was right: an expired item left un-stopped would be expired again on
  every poll forever → moved to the named keep-writes list with a red-proven test.

**The lock never runs its branch.** Re-checks also find vacuous tests: fixtures that fail an earlier
validation, so the branch under test never executes (seeded codes one character too long, refused
"not well-formed" before the lookup). → the test asserts its fixtures pass the earlier gates.

**The button and the guard disagree; a path does not ask.** Find an action that the server's
`actions` projection offers but the use-case refuses, or the reverse; an actor who acts instead of
the one who should; and **separately**, a path to the aggregate's use-case that does not ask the
rights function, or a tenant route that does not pass the door.
- A timer started by a non-assignee adult moved the task into work, which the rights function
  refuses to that adult.
- A card builder left `now` out of the facts. After the deadline the card offered "will do after
  all", and the use-case refused it.
- A generic `/conversations/{id}/messages` route checked "adult or conversation owner". The first
  attempt's author kept reading the next assignee's attempt, and the assignee got `403`.
- Dragging to Done had its own copy of the close rule, so it refused what the close button allowed.

**A hot read grows with the tenant's age.** Find a read on every touch whose rows or statements
grow with history; an answer made wrong by a read window; a replay with the same id that answers
success to a different body; an event after which a device does not learn that its item changed.
- One participant without a stored projection row widened the read window for every participant
  of the habit.
- A project lane on the today board read every closed task of the project.
- Reminder passes read every exception a rule ever had.
- A replay of a report with other attachments answered `200`.
- A bounded result still had an unbounded scan, because no index supported the window predicate.

## Lenses that do not work

- "Review the code for security issues" — returns a list of remarks and no scenario.
- A lens per file or per module — the defects live between modules.
- A lens with a severity filter ("only critical") — the re-checker self-censors the scenario that
  turns out high once traced.

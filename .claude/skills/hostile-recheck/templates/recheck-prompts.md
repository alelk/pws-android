# Hostile re-check prompts

Copy the prompt into the step plan **verbatim** (section "Sub-agents", under the table), with the
lens filled in, before any code exists. At close, the orchestrator wraps it in the brief below and
launches it unchanged. Write the prompt in the plan's language; keep the four fixed sentences:

1. "Assume the author … was wrong."
2. "Find in the code … a place where …" + concrete ways.
3. "Separately: …"
4. "Answer only what reproduces: `file:line` and a three-line scenario. An empty answer is allowed."

---

## A. Step lens (input: the plan and the code)

> Here are the plan of step "<step title>" and the code after it. Assume the author of <the area:
> the journal / the erasure / the boundary of what is personal / the budget> was wrong. Find in the
> code [and the schema] a place where <the property the step promises> does not hold: <way 1>,
> <way 2>, <way 3>, <way 4>[, <way 5>]. Separately: <a bypass — a neighbouring route or use-case
> that does the same without the new check — or the step's second promise>. Answer only what
> reproduces: `file:line` and a three-line scenario. An empty answer is allowed.

**Filled — an audit journal:**

> Here are the plan of step "what a tenant may know and take" and the code after it. Assume the
> author of the audit was wrong. Find in the code a route or a command where a security-relevant
> action or **its refusal** leaves no row in the journal: the wrapper is not attached, the outcome
> is read from the wrong place, the write landed inside the use-case's transaction and was rolled
> back, the actor is determined wrongly (role from the token instead of the database), the row
> carries text or an address. Separately: a path by which an adult without the dependant's AI
> consent still sends the dependant's words to the model. Answer only what reproduces:
> `file:line` and a three-line scenario. An empty answer is allowed.

**Filled — an erasure:**

> Here are the plan of step "the tenant that leaves" and the code after it. Assume the author of
> the erasure was wrong. Find in the code and the schema a place where the data of the tenant, its
> member or a managed dependant survives the erasure: a table without `tenant_id`, a column with an
> id under another name, a file outside the tenant's folder, a queue, an in-memory cache, a journal
> with content. Separately: a path by which a deleting tenant still receives a letter or a message,
> and a path by which a former owner performs an owner's action after the transfer. Answer only
> what reproduces: `file:line` and a three-line scenario. An empty answer is allowed.

**Filled — a personal-data boundary:**

> Here are the plan of step "<title>" and the code after it. Assume the author of the boundary of
> what is personal was wrong. Find in the code and the schema a place where the words, recordings
> or notes of an erased dependant survive the erasure (a column not named after the member, JSON,
> a journal, a queue, a file outside the member's keys, a cache), and a place where the erasure
> broke a fact of the tenant (a work item without the assignee it had, an acceptance step without
> its decision, a ledger without a row). Separately: data the "only mine" export returns beyond the
> personal scope (other members' replies, the tenant's items), and what the import carries past
> the domain's rules. Answer only what reproduces: `file:line` and a three-line scenario. An empty
> answer is allowed.

## B. Review re-play (input: the review and the code; not the plan, not the notes)

> Here are a security review and the code after its fixes. For every finding ranked critical, high
> or medium, try to reproduce its scenario against the code again, assuming the author of the fix
> made a mistake. Separately, look for a bypass: a neighbouring route or use-case that does the
> same without the new check (<device routes next to member routes; a second call of the paid
> port; a second path that creates a member>). Answer only what reproduces: `file:line` and a
> three-line scenario. An empty answer is allowed.

## C. Inventory refutation (input: the inventory and the code only)

> `<inventory file>` lists the <items> of class "<class>": <what the class claims, one sentence>.
> Your task is to refute the classification. For each item find <the case the class gets wrong:
> e.g. a write that **must survive** the refusal — a failed-attempts counter, a lock, a spent limit
> or budget, a journal or audit row, a trace of an external model call, an "attempt happened"
> mark>. Look also above the item: does the caller rely on <the effect> being already visible?
> Answer: only the contested items — `file:line`, what is lost, why it matters. An empty answer is
> allowed.

---

## The brief (what the orchestrator sends)

```text
Role: hostile re-checker, fresh context. You only read; do not edit, build or commit.

Read:
- <docs/…/plans/step-NN-….md>            # or the review, or the inventory — the promise
- the code under <dirs>, the schema under <migrations dir>
Do not read: <docs/…/plans/step-NN/*.md> (stage notes), <AUTONOMOUS-DECISIONS-step-NN.md>,
             the git log messages of this step.

Task (verbatim from the plan):
<the prompt>

Answer form, nothing else:
<Id>. <file:line>[, <file:line>]
      <precondition>
      <call>
      <observable wrong result>
      [rank: high|medium|low]
Ids: <A1, A2 …> for this lens. If nothing reproduces, answer exactly: "empty".
```

Ids are prefixed by lens (`A`, `B`) so the triage, the tests and the close note share them.

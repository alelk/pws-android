# "For the next stage" — the producer's handoff section

Written by the producer (usually the server half) at the end of its stage file, after "Executor
notes". It is the consumer's (usually the client half) whole input about the producer's work. The
orchestrator does not retell it; the consumer brief points at it.

```markdown
## For the next stage (<client>)

The <server> is done and committed (`<hash>`); <client> — the screens of NN.k (main plan, "NN.k").

- **Routes.**
  - `GET /v1/<resource>?<param>=<values>` — <auth: none | member | device>; → `<ResponseDto {fields}>`.
    <What a missing param means.>
  - `POST /v1/<resource>` — body `<RequestDto {fields}>`; the client sends `<constant or value>`.
    Refusal: `<status>`, `details.reason = <reason_constant>` (+ `details.<extra>`): <what the screen
    should do>.
  - `PUT /v1/<resource>/{id}/<sub>` `<RequestDto>` → `<status>`.
- **Types and constants.** `<Dto>.<field>` (new); enum `<Name>` values `<A, B>` on the wire as names;
  reasons `<ValidationReasons.X, Y>` (shared constants — never match on message text).
- **Live signals.** `<event/signal name>` after `<action>`; none for `<other action>`.
- **Rights.** Who sees/does what: <role → allowed actions>; a refused action answers `<status/reason>`.
- **Not done on the server** (do not work around it): <list with O-ids>.
- **Test fixtures.** `<fake/test helper>` to use; existing tests now send `<field>`.
```

Rules:

- Only facts that exist in the committed code: route, body, status, reason constant, field name.
  No plans ("will be added").
- Every refusal the screen can meet is listed with its machine reason.
- What is deliberately missing is named with its question id — the consumer must not invent it.
- The consumer answers with "Handoff gaps" in its own notes if something it needed was not here.

*Evidence:* family-planner stage files 80.2, 80.3, 81.2, 81.3, 81.6, 81.8 each carry a "For the
client" section written by the server half for the client half (junior tier) that followed.

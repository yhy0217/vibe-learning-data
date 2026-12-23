# Triage source-of-truth write violations into Linear tickets

During service extraction, one service becomes the source of truth for a set of entities while
other services (usually the monolith) still hold code that writes them. A **write enforcer** —
a Hibernate pre-update listener backed by a checker such as `ShippingMigratingEntitySourceChecker`
— logs a violation every time a non-owning service mutates a guarded entity. In SHADOW mode it
only logs; in ENFORCE mode it throws. The goal of this skill is to convert the SHADOW-mode log
noise into an actionable, de-duplicated backlog: one Linear ticket per underlying cause, each with
a concrete recommended fix.

This is a **diagnosis-and-ticketing** skill. You are not fixing the violations here — you are
producing tickets that another agent or engineer will implement.

## Inputs you need from the user

Confirm both before doing anything else:

1. **The checker class** (e.g. `ShippingMigratingEntitySourceChecker`). Everything about the
   Datadog query is derived from it — do not guess the log string.
2. **The Linear project** to file into. If they don't name one, ask whether to create a new
   project or reuse an existing one. Never scatter tickets across the default backlog.

Ask the user for prior-art fix PRs — one "simple" example, one "complex" example — as they make the
recommended-fix section of each ticket concrete and are worth linking. If they don't have their own,
the reference PRs from the origin shipping investigation are:

- **Simple** (remove a redundant write): <https://github.com/Faire/backend/pull/277091>
- **Complex** (move the write into the owning service via RPC/event):
  <https://github.com/Faire/backend/pull/275179>

## Step 1 — Read the checker to build a precise query

Open the checker class and the listener that calls it. Extract:

- **The exact log message** it emits (e.g. `"Shadow-mode shipping write violation"`). This is the
  literal you search for — a fuzzy guess will silently miss logs.
- **The owning service name** and the **product area** tag on its logger — useful query filters and
  needed to phrase tickets.
- **The guarded entities** (what base type the checker rejects writes to) and **which enforcement
  mode** is live. Only SHADOW-mode violations are log-only; if it's already ENFORCE, the "violations"
  are runtime failures and the framing changes — flag that to the user.

## Step 2 — Query Datadog, grouped by stack fingerprint

Raw log volume is misleading: one bad call site can emit thousands of identical logs. What you want
is the set of **distinct stack traces**. Datadog fingerprints each error's stack into a hash — group
by that to collapse duplicates.

Use `analyze_datadog_logs` (SQL over the `logs` table) rather than reading individual log lines:

```sql
SELECT "@error.fingerprint" AS hash, count(*) AS n
FROM logs
WHERE "@error.stack" IS NOT NULL
GROUP BY hash
ORDER BY n DESC
```

with the search scoped to `env:production "<exact log message>"` over the window the user wants
(default: past 1 day). Then pull one representative stack per hash:

```sql
SELECT "@error.stack" FROM logs WHERE ... LIMIT 1
```

Tips for querying:

- Attribute translation: a custom attribute `custom.foo` is queried as `@foo`. Fingerprint/stack
  fields live under `@error.*`.
- If `extra_fields`/`extra_columns` with a bare `*` fails to parse, pass it as a single-element list
  (`["*"]`), or select the specific column you need.
- If a log-pattern **clustering** job hangs or returns Cancelled, don't fight it — the SQL
  `GROUP BY` aggregation above is the reliable path.

Account for **every** distinct trace — a low-count hash is still a real cross-service write and gets
triaged like any other, not dropped as noise. The count per hash is a **priority signal**, not a
filter: high-count hashes are systemic and rank higher, but low-count ones still need a ticket (or an
explicit, logged decision with the user if one is genuinely out of scope).

## Step 3 — Trace and classify each distinct violation

For every hash, walk the representative stack top-down to the first frame in the **non-owning**
service that writes a guarded entity. Read that code and answer: _what entity, what fields, and why
is it being written here?_ Then classify into one of two fix patterns:

- **Simple — remove a redundant write.** The write isn't real domain mutation: it's a no-op, a
  duplicate of a write already done elsewhere, or exists only as a side effect (a classic is
  `session.update(entity)` used purely to bust a wire/proto cache after mutating an in-memory
  collection). Fix: delete it, or replace it with the direct primitive (e.g. invalidate the cache
  directly). Small PR.
- **Complex — move the write into the owning service.** The write is genuine domain state change.
  Fix: route it through the owning service via an **existing** RPC/event if one already covers it,
  or a **new** one if not. Larger PR. Prefer reusing an existing RPC over inventing an event when a
  suitable one exists — check before recommending a new mechanism.

**Deduplicate by root cause, not by hash.** Distinct hashes frequently bottom out in the same shared
helper or primitive (e.g. several call sites all funnel through one factory that does the cache-bust
write). Collapse those into **one ticket for the shared cause**, and note the other hashes/call sites
it transitively resolves. Conversely, one handler can contain two genuinely different writes that
need separate treatment — split those. The mapping from hashes → tickets is judgment, not 1:1.

Also check whether the offending path already has a partially-built escape hatch (e.g. the owning
service already has a sibling handler/consumer, or the RPC is already flipped in production for some
call sites). That often turns a "complex" ticket into a near-term "cut over the last caller and
delete the old path" ticket. Don't assume; read the routing/registration code.

## Step 4 — Confirm categorization before filing

Present a compact summary table to the user first — hash count, offending `file:line`, entity/fields,
proposed category, and one-line fix — grouped by the root-cause dedup from Step 3. Let them correct
classifications; in this domain the owning-team's context routinely overrides a purely code-based
guess (a write that looks redundant may be load-bearing, an RPC may already be rolled out, a pipeline
may be mid-migration by another team). Go one-at-a-time for anything ambiguous or architecturally
significant; batch the clear-cut ones.

Do not assert unverified behavior in a ticket. When a fix depends on a runtime assumption (e.g. "no
side-effect events fire", "the brand order is in state X so the event is ignored"), phrase it as
something to **verify during implementation**, not as established fact.

## Step 5 — File the tickets

Confirm/create the project, then create one ticket per root cause with `save_issue`. Before creating,
list the project's existing issues and skip causes already ticketed — this skill should be safely
re-runnable as new violations appear. Set the team, the project, and a priority informed by the
Datadog counts (systemic/high-count → higher). Note that Linear may reassign issue identifiers when a
project moves teams (e.g. `SHIP-66` → `VALP-19`); always use the identifier returned by the API for
follow-up updates, not one you remember.

### Ticket template

Use this structure so tickets are consistent and an implementer can start without re-deriving your
analysis:

```text
## Violation
<Which entity/fields are written from where. Quote the offending code with `file:line`.
Name the log message and enforcement mode.>

## Scope of this ticket
<If this cause transitively covers other hashes/call sites, or if a handler has multiple writes and
only some are in scope, say so explicitly with a checklist of what's in vs. out.>

## Recommended solution
<Simple: what to remove/replace and why it's safe. Complex: the exact mechanism — an existing RPC
(with its client-mode setting), a new RPC, or an event — and the concrete call-site change. Prefer reuse.>

## Verify during implementation
<Runtime assumptions the fix depends on, framed as things to confirm — not asserted as fact.>

## Reference PRs
<Simple-fix exemplar PR; complex-fix exemplar PR, if the user provided them.>

## Related
<Cross-links to sibling tickets and any transitively-resolved violations.>
```

## Worked example (shipping)

The origin case: `ShippingMigratingEntitySourceChecker` logged `"Shadow-mode shipping write violation"`
whenever the monolith wrote `DbShipment` / `DbShipmentTrackerAssociation` etc. Grouping ~17 raw
signatures by stack hash and tracing each collapsed them into a handful of root causes — e.g. many
bottomed out in one `ShipmentItemFactory` cache-bust `session.update(dbShipment)` (one **simple**
ticket, resolved several hashes), while a genuine in-transit state advance became a **complex** ticket
routed through the existing `advanceShipments` RPC. Deduping by cause rather than by hash is what kept
the backlog small and each ticket independently actionable.

## Tooling notes

- Datadog and Linear are MCP servers; both may require an authenticated session. If a tool is
  unavailable, tell the user it needs authorization rather than fabricating results.
- Keep Linear writes frugal and idempotent — one ticket per cause, updated in place on re-runs, not
  re-created.

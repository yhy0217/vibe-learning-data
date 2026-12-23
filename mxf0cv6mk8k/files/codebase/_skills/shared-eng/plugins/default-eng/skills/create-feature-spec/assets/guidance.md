# Feature Spec Guidance (default seed)

> **Seed file.** Copy this to `.agents/feature-specs/guidance.md` in a target
> repository and customize. This seed is **repo-agnostic**: it defines the
> "must know" bar, update restraint, and general content standards. Each repo
> should add local rules (e.g. whether code/file/class references are allowed,
> required section shapes, RFC 2119 language, separate business vs technical
> docs).

Repo owners should edit this file so agents follow local policy for when to
write specs and what they may contain.

---

## Role of a feature spec

Feature specs capture only **significant / important system behaviour** —
durable context that contributors must not miss. They help agents reason about
a feature faster without rediscovering the system from scratch each run.

They are **not** a second copy of the code or a changelog of every change.
Prefer short orientation plus durable invariants. Omit anything that fails the
"must know" bar below.

### The "must know" bar

Before adding or updating anything in a feature spec, ask:

> Is this something that everyone **MUST KNOW** when contributing to this
> feature?

- **Yes** → it belongs in the spec (purpose, durable invariants, non-obvious
  contracts, behaviour that is easy to miss and costly to get wrong).
- **No** → leave it out. Routine implementation detail, local wiring, and
  anything discoverable by reading the code without extra context does **not**
  belong in the spec.

Only significant / important system behaviour clears this bar. When in doubt,
omit.

A good feature spec answers:

1. **What is this feature?** (1–3 sentences)
2. **What must stay true?** Invariants, contracts, and non-obvious decisions
   that are easy to miss
3. **What else does this repo's guidance require?** (e.g. where to look,
   normative business rules) — customize below for your stack

A bad feature spec narrates low-level implementation, walks every call site, or
grows after every unrelated code change.

**Bias toward omission.** Prefer deleting stale or marginal content over adding
new sections.

## When to create vs update a feature spec

1. **Create** a new feature-spec skill only when the user asked to, and the
   feature has non-trivial behaviour worth capturing (things contributors MUST
   KNOW).
2. **Update** an existing feature-spec skill only when the user asked to. If
   they asked to keep it in sync with a code change, still apply the update
   gate below — including the "must know" bar.
3. **Do not create** a feature spec because you added a feature in the same
   change, or for trivial modules where the code is self-explanatory.
4. **Do not update** a feature spec merely because you touched files under its
   scope. Implementation churn that leaves documented behaviour correct is not
   a maintenance trigger.
5. **Do not expand** a feature spec "while you're here" with content that fails
   the "must know" bar.

### Update gate (default: no)

Before editing any feature-spec file, answer **both**:

1. Did this change make something **already stated** in the feature spec
   incorrect or misleading?
2. For any **new** content you are tempted to add: is this something that
   everyone **MUST KNOW** when contributing to this feature?

- If (1) is **No** → leave the feature spec untouched. Do not open it to
  "refresh" wording.
- If (1) is **Yes** → make the **smallest** edit that restores correctness.
  Prefer deleting stale sentences over adding new sections.
- If (2) is **No** → do **not** add the new content, even if the change is
  interesting or nearby.

## Writing guidelines

- Orient first: purpose, then only the behaviours/invariants that clear the
  "must know" bar.
- Describe **what the system does and what must stay true**, not how every
  layer is wired.
- Whether to name files, classes, symbols, or modules is **repo policy** —
  customize this file. Do not invent a stack-specific style if this guidance
  does not define one.
- Use plain language; avoid jargon that won't age well.
- Be specific enough that an agent can decide what matters, but not so granular
  that routine refactors force a feature-spec update.
- Keep feature specs short. Prefer **~30–80 lines** for `SKILL.md`. Move rare
  depth to `references/` only when truly needed; most features need none.

## Required and preferred sections

- Every feature spec MUST include the "Purpose and scope" section (or
  equivalent from the repo template).
- Include other template sections only when they clear the "must know" bar.
  Delete empty sections.
- Rename section headings if a more natural name fits the feature and the repo
  template allows it.

## Section-by-section content guide

Repos may adapt or replace these sections via
`.agents/feature-specs/spec-template.md`. Use the "must know" bar for each.

### Purpose and scope

**Always include this section.** It orients the reader immediately.

- State what the feature does in 1-3 sentences.
- Define the boundary: what this feature spec covers and what it does not.
- Mention the primary consumers or surfaces if that clarifies scope.

Good:

> This feature spec describes eligibility, caching, and mutation behaviour for
> the feature so agents preserve correctness across related surfaces.

Avoid:

> This feature spec documents the folder that contains the feature.

### Key behaviors and flows

**Include only for non-obvious product behaviour that clears the "must know"
bar.**

- Describe what the system does, not how every layer is wired.
- Use numbered lists for sequential flows, bullets for independent behaviours.
- Call out conditional behaviour (e.g., "When the experiment is enabled, X;
  otherwise Y").
- Include edge cases only when they are easy to miss and costly to get wrong.

### Data and state

**Include when the feature has meaningful state management that contributors
MUST KNOW.**

- Identify where the source of truth lives (database, cache, in-memory store,
  session, etc.).
- Describe derived state at a high level.
- Note caching strategies and invalidation patterns when correctness depends
  on them.
- Call out consistency or concurrency constraints when important.

### API integrations and side effects

**Include when the feature interacts with external systems in non-obvious ways
that contributors MUST KNOW.**

- List external systems involved (by purpose, not raw URLs).
- Describe side effects: cache invalidation, event publishing, downstream
  notifications.
- Note service or client/server boundaries when relevant.

### Settings, feature flags, and configuration

**Include when behaviour is gated by settings or flags that contributors MUST
KNOW about.**

- Name the setting/flag and describe what it controls.
- Describe the behaviour in both the enabled and disabled states.
- Note if the flag is temporary (experiment) vs. permanent (configuration).

### Observability and analytics

**Include when the feature has instrumentation that agents must preserve.**

- Name the important events or traces; skip exhaustive catalogs unless the
  catalog itself is the durable contract.
- Note triggers and payload fields only when that is not obvious from the call
  site.

### Risks, assumptions, and invariants

**Include when there are non-obvious constraints that contributors MUST KNOW.**

- Document assumptions that are not enforced by types or schema.
- State invariants that must hold for correctness.
- Note known limitations or maintenance risks.

## What not to include

Do **not** put these in a feature spec (they fail the "must know" bar):

- Low-level implementation walkthroughs that restate the code
- Exhaustive inventories of every file, consumer, or helper
- Line numbers, PR narratives, or "as of this change" changelog notes
- Restatements of types, signatures, or schemas that are already in source
- Anything that is interesting but not something everyone MUST KNOW when
  contributing to the feature

If you are tempted to add any of the above after a code change, leave the
feature spec alone.

## Maintenance triggers

**Default: do not update the feature spec.**

Edit feature-spec documentation in the same PR as the code change **only when**
the update gate above is true (including the "must know" bar for new content):

| Situation                                                          | Action                                                   |
| ------------------------------------------------------------------ | -------------------------------------------------------- |
| Documented scope, invariant, or top-level flow is now wrong        | Smallest fix in `SKILL.md`                               |
| Detailed claim in a companion doc is now false                     | Fix the relevant `references/*.md` or `assets/*.md` file |
| Template/example content in `assets/` is wrong                     | Fix that `assets/` file                                  |
| A referenced script's contract no longer matches product behaviour | Fix `scripts/` **and** the markdown that describes it    |
| Implementation changed but every documented claim remains true     | **No feature-spec edit**                                 |
| Temptation to add detail that fails the "must know" bar            | **No feature-spec edit** — leave it in code              |

## Quality checklist

Use this checklist to evaluate a finished feature spec:

1. **Must-know only** - Every claim clears: "everyone MUST KNOW this when
   contributing to this feature"
2. **Behaviour over implementation** - Captures durable behaviour and
   invariants, not a second copy of the code
3. **Survives refactors** - Avoids brittle detail; routine local changes should
   not force a rewrite
4. **Right granularity** - Covers a feature/product area, not a single file or
   the entire system
5. **Concise** - Prefer ~30–80 lines; an agent benefits from reading it before
   diving into code
6. **No placeholder sections** - Every section present adds real value
7. **Current** - Reflects actual behaviour today; does not accumulate
   implementation chatter
8. **Update restraint** - Would not need an edit for a typical local
   implementation change
9. **Matches repo policy** - Follows any local rules added to this file (code
   references, section shape, language, etc.)

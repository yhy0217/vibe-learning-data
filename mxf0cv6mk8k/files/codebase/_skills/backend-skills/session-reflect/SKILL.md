---
name: session-reflect
description: >
  Analyze a completed agent session transcript to extract actionable learnings
  and draft skill updates. Captures user corrections, agent self-corrections,
  and workflow discoveries so future agents avoid repeated mistakes. Use this
  skill after a coding session ends, when the user says "reflect on this
  session", "extract learnings", "what did we learn", "update skills from this
  session", "create skill from this conversation", or any request to persist
  session knowledge into skills. Also use when someone says "self-reflect",
  "session learnings", or "continual learning".
paths:
  - .agents/**
  - .claude/**
  - AGENTS.md
  - CLAUDE.md
metadata:
  id: 15082233-c470-4488-9fdc-fa0d6080984e
  version: 11
  product_area: AI_TOOLS
---

# Session Reflect

Extract actionable learnings from an agent-user session and route each one to the
right destination. The output is structured content ready for a downstream
workflow to apply — this skill does not create branches or PRs itself.

**Default outcome is no-op.** An empty reflection is success. Prefer stopping with
no file changes over a thin PR that documents traps, preferences, or one-session
redirects. When unsure whether a learning is team guidance vs. personal taste,
drop it.

**Write for an agent with no context on this area.** Whatever you draft is read
in some future session by an agent that was not here. Keep a learning only if
such an agent would hit the same situation and do something different because of
it. Two consequences shape everything below:

- **Generalize past the session's instance.** A rule that needs the one setting,
  module, class, or vendor from this session named inside it does not transfer.
  Naming a durable shared artifact — a helper, a command flag, a CI job — is the
  opposite, and is what makes a rule usable.
- **Write the rule, not the investigation.** How you searched, what you ruled
  out, and the evidence you gathered are not guidance. Add a procedure only when
  a future agent will run it to do their own task.

## When This Produces Value

Not every session yields learnings. Only proceed when the transcript contains at least one of:

- **User correction** — the user told the agent it was wrong and provided the right approach
- **Durable policy request** — the user stated a rule agents should follow going forward,
  without correcting a prior mistake ("agents should always…", "our standard is…",
  "persist this as team guidance")
- **Agent self-correction** — the agent recognized its own mistake before the user intervened
- **Workflow discovery** — a non-obvious sequence of steps, tool usage, or configuration was discovered during the session
- **Environment gotcha** — a setup issue, missing dependency, or platform-specific behavior that cost time to debug

If none of these are present, respond: "No actionable learnings found in this session." and stop.

## Guiding Principle — Protect Context

Every checked-in skill adds always-loaded description metadata to **every future
agent session**. Over-producing skills causes context rot: discovery gets noisy
and each session pays a token tax forever. So this skill is deliberately
conservative. Consequences:

- **Empty is the default.** Most sessions should produce zero `changes` and zero
  `tooling_issues`. A merge does not obligate a skill PR.
- **Not every learning belongs in a skill.** A deterministically-enforceable
  rule belongs in a linter, not a probabilistic instruction. A project fact
  belongs in the repo's existing memory home, not a discovery-cluttering skill.
- **Updates still cost review attention and skill bloat.** Prefer extending an
  existing skill over creating one, but prefer **no update at all** over stuffing
  a domain skill with session-local guidance. "Updates are cheaper than creates"
  is not permission to write on every reflection.
- **Team standard ≠ requester preference.** Persist only guidance another engineer
  on this team would endorse as repo policy. Personal process taste (PR stacking
  style, how aggressively to document edge cases, commit aesthetics) is noise
  unless the transcript shows it is already a repo-enforced standard or the user
  explicitly frames it as durable agent/team policy.

## Workflow

### Phase 1 — Extract Candidate Learnings

Scan the session transcript. For each candidate, capture:

| Field               | Description                                                                              |
| ------------------- | ---------------------------------------------------------------------------------------- |
| **Signal**          | A paraphrased description of the exchange that surfaced the learning (never raw quotes)  |
| **Category**        | One of: `user-correction`, `self-correction`, `workflow-discovery`, `environment-gotcha` |
| **Evidence**        | One of: `user-validated`, `outcome-validated`, `unvalidated` (see below)                 |
| **Actionable rule** | A concise imperative instruction a future agent should follow                            |

#### Category Reference

These are patterns to **look for** in the transcript — not phrases to include verbatim in your output.

**user-correction** (high priority) — the user explicitly corrected the agent or
established durable team/agent policy. Look for: user saying something was wrong,
redirecting the approach, reverting agent's work, providing the correct
alternative, or stating a durable rule without a prior mistake ("agents should
always…", "our standard is…", "persist this as team guidance"). Also look for
the user correcting the agent **while it was following guidance from an existing
skill or `AGENTS.md`** — that is direct evidence the documentation itself is
stale, and routes to the correction path in Phase 4.

**self-correction** (extraction only) — the agent caught its own mistake before the user did.
Look for: agent retrying after failure, agent acknowledging an error and switching approaches mid-task.
Do **not** treat these as sufficient to write skills; they need user endorsement or a tool route.

**workflow-discovery** (extraction only) — a non-obvious sequence of steps was essential to the task.
Look for: required ordering of operations, multi-step workarounds, tool combinations, config that had to be set.
Do **not** treat these as sufficient to write skills without user endorsement of a durable rule.

**environment-gotcha** (extraction only; usually tool or noise) — setup or platform issues that consumed debugging time.
Look for: missing commands followed by installation, platform-specific behavior, undocumented service dependencies.
Prefer a `tool` issue or drop; do not encode one-off setup pain into skills.

#### Evidence Strength (merge-outcome validation)

When the autobot merge flow invokes this skill, the session's PR was **MERGED** —
a real outcome signal, so use it. When invoked **manually** (e.g. "reflect on this
session"), do NOT assume any merge occurred; tag learnings only by the evidence
that actually exists. Tag each learning:

- **user-validated** — the user directly endorsed the approach as correct or as
  durable team/agent policy. This includes explicit corrections **and** unprompted
  policy requests even when the agent did not take a wrong turn first. Highest
  priority — never discarded _for lack of evidence_. This exempts the learning
  from the evidence gate, NOT from the Filtering Criteria: user validation must
  still clear generalizability, team-standard, and already-covered bars (a
  correction about one variable name, a one-task redirect that restates existing
  docs, or a policy request that is merely requester taste is not persistable).
- **outcome-validated** — a real merge/ship confirms the learning is sound: the
  corrected/shipped approach it points to actually landed in a merged PR. Only
  tag this when such an outcome genuinely occurred — never assume one on a manual
  or unmerged run. **Outcome-validation alone must not produce skill/memory file
  changes** — a merge endorses the code, not a documentation drive from every
  trap escaped along the way. Use it only as support for a `user-validated`
  learning, or to file a `tool` issue when the pattern is deterministically
  enforceable.
- **unvalidated** — the agent's own judgment, not clearly load-bearing for the
  merged outcome. **Never produce skill/memory file changes from `unvalidated`
  learnings.** Route to `tooling_issues` only if a linter/CI gate could enforce
  the pattern every time; otherwise drop as noise.

**Merge-outcome is not a skill-PR trigger:** the merge confirms the _shipped
code approach_ is sound. It does **not** mean traps, fixture layering choices,
or process redirects from the session should be written into skills. Prefer
no-op after a merge unless a **user-validated** learning still clears every
filter below.

Self-corrections and workflow discoveries are extraction signals only. They
become persistable skill/memory changes **iff** the user later endorsed the
general rule — by correction or explicit durable-policy request (upgrade to
`user-validated`), or they qualify as a `tool` issue.
Do not keep abandoned-approach anti-patterns as skill bullets solely because
they are non-obvious.

#### Filtering Criteria

**Discard** candidates that match any of:

- Specific to a single file path, variable name, or one-off debugging step, or
  only meaningful with this session's setting, module, class, or vendor named in it
- Already common knowledge (e.g., "run tests before committing")
- Too vague to act on (e.g., "be more careful")
- Ephemeral state (e.g., "the staging server was down")
- User preference without rationale (e.g., "I prefer tabs" — unless the repo enforces it)
- **Requester-local taste / process preference** — guidance that reflects how this
  requester likes work organized (PR stacking vs independent, how much edge-case
  docs to write, commit/PR aesthetics) rather than a correctness, safety, or
  repo-enforced standard. When unsure, drop.
- **Task-local redirect** — the user corrected this session's deliverable without
  stating a durable team/agent rule (no "always/never/agents should…", no "our
  standard is…"). Fixing one PR's base branch is not automatically a skill update.
- **Already approximately covered** — existing skills/`AGENTS.md` already point the
  right way. Do not add reinforcing bullets, repair playbooks, restatements, or
  wording that merely sharpens correct guidance the agent failed to follow.
- **Already enforced** — the compiler, a linter, or an existing CI gate fails on it
  today. The agent is already told; nothing to write, not even a `tool` issue.
- Flailing — a `self-correction`/`workflow-discovery` whose abandoned approach yields no generalizable, non-obvious takeaway (situationally wrong for this one task, not a general trap)
- Interim migration or cleanup mechanics whose only remaining value is finishing deletion or phase-out of a setting, flag, API, type, or feature the session is removing — including playbooks for "how to safely delete the next N of these"

**Keep** only candidates that pass **all** of:

- **Actionable** — a future agent can follow it as a concrete imperative, not a sentiment
- **Generalizable** — it prevents a class of errors across future work, with durable value beyond the current cleanup or migration program. "Will recur for remaining instances of the same deletion" does **not** satisfy generalizable for a skill or skill update
- **Non-obvious** — a new agent in the same area would waste 5+ minutes without this knowledge, or it captures institutional knowledge not written down elsewhere
- **Substantive** — it changes correctness, performance, safety, or large recurring time-loss — not style, taste, or documentation aggressiveness
- **Team-standard** — another engineer on this team would endorse it as repo/agent
  policy, not only this requester's preferred workflow
- **User-endorsed for docs** — skill/memory file changes require `user-validated`
  evidence (see Evidence Strength): a user correction **or** explicit durable-policy
  request. Exception: `correction: true` updates that fix demonstrably wrong
  existing guidance the user contradicted.

**Anti-pattern (cleanup playbooks):**

- Do NOT: persist "how to finish removing FeatureX flags" into a domain skill because more FeatureX flags remain
- Instead: keep only if the rule is a durable engineering pattern that outlives FeatureX; otherwise drop as noise

**Anti-pattern (noisy reflection PRs):**

- Do NOT: open a self-reflect PR that bundles unvalidated traps, restates `AGENTS.md`, or encodes one requester's process taste
- Instead: no-op, or file at most one tightly scoped `user-validated` correction/update that clear every filter above

### Phase 2 — Classify Each Learning (four-way routing)

Every surviving learning is exactly one of four classes. The class determines
its destination — do not default everything to a skill.

| Class      | What it is                                                                                                | Destination                                                                       |
| ---------- | --------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------- |
| **skill**  | A generalizable, reusable **procedure or judgment** — "how to do X well", multi-step guidance             | SKILL.md change (create/update per Phase 3)                                       |
| **tool**   | A **deterministically-enforceable pattern** a linter, codemod, or CI gate could catch every time          | A `tooling_issues` entry — do NOT write a skill                                   |
| **memory** | A project-specific **fact**: environment gotcha, internal API behavior, team convention (not a procedure) | The repo's EXISTING memory home, narrowest first — see the hard constraints below |
| **noise**  | Anything that survived extraction but is too narrow, obvious, or ephemeral to persist                     | Dropped                                                                           |

Why the split matters:

- **Skills that should be tools waste context and help only probabilistically.**
  If a machine can enforce it deterministically every time, a linter/CI rule is
  strictly better than a skill instruction an agent might or might not load.
- **Facts filed as skills clutter skill discovery.** A fact ("service X requires
  header Y") is not a procedure; burying it in a new skill makes every future
  session scan past it. Facts belong in the existing memory home.
- **Over-producing skills causes context rot** (see Guiding Principle).

Hard constraints for `memory`:

- **Never create a new skill just to hold a fact.** Route it into an existing
  related skill's content/references, or into `AGENTS.md` for cross-cutting facts.
- **Never invent a new top-level directory** as a memory home.
- **Follow the repo's existing memory convention, narrowest home first:** an
  existing related skill's content/references → the repo's existing
  `.agents/knowledge/` layout (only if the repo already has one, e.g.
  `.agents/knowledge/<area>/<topic>.mdc`) → `AGENTS.md` for genuinely
  cross-cutting facts no narrower home covers. `AGENTS.md` is loaded
  unconditionally every session (heavier than a progressively-disclosed skill),
  so it is the last resort, and keep the addition minimal — a fact is one line,
  not a section. Never invent a convention the repo does not already use.

### Phase 3 — Deduplicate Against the Target Destination

Deduplicate each learning against **its own destination** (from Phase 2), not
blindly against skills. A `tool` learning is NOT dropped just because a skill
already documents it — see below.

Scan existing skills in the repository:

```bash
find "$(git rev-parse --show-toplevel)" -name "SKILL.md" \
  -not -path "*/node_modules/*" \
  -not -path "*/.venv/*" \
  -not -path "*/fixtures/*" \
  -not -path "*/examples/*" \
  -not -path "*/tests/*" \
  -not -path "*/session-reflect/*"
```

For each found skill, read the **frontmatter description and rule/instruction sections** (not the full body of large skills). A learning is **already covered** if an existing skill:

1. Contains an equivalent instruction or rule, OR
2. Addresses the same failure mode, even with different wording

A learning that **contradicts** what its target destination currently documents
— whether that destination is a skill, `AGENTS.md`, or another memory home — is
NOT covered by it. Do not drop it as a duplicate here; it flows to Phase 4's
correction path.

Then dedup by class:

- **skill** — drop if an existing skill already covers it (above).
- **memory** — dedup against the **target memory home resolved in Phase 2**, not
  just skills: scan whichever home the fact routes to — a related skill's
  content/references, the repo's existing `.agents/knowledge/` file, or
  `AGENTS.md` (plus any imported `CLAUDE.md`). Drop only if the fact is already
  documented there; if the home documents a **contradicting** fact, keep the
  learning for Phase 4's correction path.
- **tool** — do NOT drop merely because an existing skill covers it: a pattern
  currently documented only as probabilistic skill guidance is exactly what we
  want to **escalate** to deterministic enforcement. Drop only if an equivalent
  lint rule / codemod / CI gate already exists in this repo. Dedup uses only the
  current repo's contents — never look up GitHub issues.

If every candidate is dropped, respond: "No persistable learnings from this session (default no-op)." and stop.

### Phase 4 — Decide: Update vs. Create (asymmetric bar)

For `skill` and `memory` learnings, decide the change_type. The bar is
deliberately asymmetric — and **biased toward no change**:

- **NO-OP (default)** — if nothing is clearly `user-validated` team policy that
  existing docs miss or get wrong, stop. Do not invent a PR to "capture the
  session." Volume cap: **at most one** skill/memory file change per reflection
  unless there are **≥2 independent user corrections** that each independently
  clear every filter. Prefer one correction of wrong docs over several additive
  bullets.
- **UPDATE an existing skill (or `AGENTS.md`)** — cheaper than creating a skill,
  still costly in review and bloat. Allowed only from **`user-validated`**
  evidence that passes Filtering Criteria (including team-standard and
  already-approximately-covered). Prefer fixing wrong guidance over appending.
  Prefer noise over stuffing a task-local procedure into a domain skill.
- **CREATE a new skill** — expensive; permanently adds always-loaded description
  tokens to every future session. A new skill is only justified when the domain
  needs a reusable multi-step procedure that progressive disclosure would load.
  If a one-line `AGENTS.md` fact or an existing-skill bullet is enough, update
  those instead — do not create a new skill just because related learnings share
  a theme. Creation requires **`user-validated`** evidence plus one of:

  - **Major single failure** — a single learning that caused a **major,
    clearly-generalizable failure** needing a procedure (not a one-liner) is
    sufficient.
  - **Related learnings cluster** — **≥2 independent related learnings** pointing
    at the same missing domain; this is **necessary but not sufficient** on its
    own (the procedure criterion above still applies).

  Otherwise **downgrade**: file the candidate as an update to the nearest related
  skill, or route it to `memory` — or drop.

- **CORRECT an existing skill (or memory home, e.g. `AGENTS.md` or a
  `.agents/knowledge/` file)** — when a `user-validated`
  learning contradicts guidance the docs currently give (typically surfaced
  because the agent followed a skill and the user corrected it anyway), draft an
  update that **fixes the stale guidance in place** — rewrite or remove the wrong
  instruction, never append a contradictory rule beside it. Flag the entry
  `correction: true` and quote the stale guidance in a `replaces` field — the
  flag earns the change extra reviewer scrutiny, and the quote lets the applying
  agent locate exactly what to replace (see Phase 5 and the Output structure).
  Only `user-validated` evidence may correct existing guidance; on an
  `outcome-validated` or `unvalidated` contradiction the existing docs win and
  the learning is dropped.

Additional creation/update rules:

- **`unvalidated` and `outcome-validated-only` learnings may NEVER justify
  creating or updating a skill or `AGENTS.md`.** They may only become
  `tooling_issues` when deterministically enforceable.
- Every `new` proposal must include a one-line **`justification`** in the output
  stating why an update to an existing skill was not possible.

Group related learnings — multiple corrections about the same topic become a
single update, not separate entries.

### Phase 5 — Draft Changes

For **skill updates** (and `memory` written into an existing skill or `AGENTS.md`),
draft the specific lines to add. Follow the existing style and structure. Place
new rules or facts near related existing content.

For **new skills**, draft a complete SKILL.md following this template:

```markdown
---
name: <kebab-case-name>
description: >
  <One paragraph: what this skill teaches and when to use it. Include trigger phrases.>
metadata:
  id: <generate a new UUID v4>
  version: 1
  product_area: <appropriate area>
---

# <Title>

<1-2 sentence overview.>

## Rules

- <Imperative instruction 1>
- <Imperative instruction 2>

## Anti-pattern

<Only when a rule is non-obvious — one minimal paraphrased bad→good pair.>

- Do NOT: <the concrete mistake, paraphrased — never raw transcript content>
- Instead: <the correct pattern>

## Context

<Brief explanation of WHY these rules exist — what goes wrong without them.>
```

For **tool** learnings, do not draft any file change. Draft a `tooling_issues`
entry: a `title`, a `description`, and `acceptance_criteria` for a lint-rule /
codemod / CI-gate issue. Use the deterministic title format
`[self-reflect-tooling] <short-rule-slug>` so whatever downstream step files the
issue can find-or-update an existing one by exact title. Do not query GitHub for
open issues yourself — dedup only against this repo's contents (Phase 3).

Drafting rules:

- Each rule is a single imperative sentence
- Include the "why" as a `## Context` section, not inline with each rule
- When a rule is **non-obvious**, pair it with exactly one clearly-labeled
  bad→good anti-pattern (the concrete trap and its fix) — in the `## Anti-pattern`
  section for new skills, or inline next to the added rule for updates. Omit it
  for self-explanatory rules; a bare negative example without its fix is never
  allowed
- For `correction: true` entries, put only the corrected replacement text in
  `drafted_content` and quote the stale guidance being corrected in the separate
  `replaces` field — never mix locator notes into the drafted content, and never
  draft the fix as an addition alongside the stale rule
- Never include source refs, PR links, session dates, or attribution in drafted
  content — agents gain nothing from provenance; it lives in the PR body only
- State the rule once, where it belongs. Adding it again to a checklist, a
  warnings list, or a second section is churn, not emphasis
- Add a new section only for a procedure a future agent will run for their own
  task, and a command block only for a command they will actually type
- Keep new skills under 50 lines
- Scope the `description` to realistic trigger phrases for the domain, never to
  this session's instance names

## Output

Present the drafted changes in this structure. Every entry in `changes` carries a
`class` (`skill` or `memory`); `tooling_issues` holds the `tool` learnings; `noise`
is simply omitted.

```yaml
changes:
  - target_path: ".agents/skills/<name>/SKILL.md"
    class: "skill"
    change_type: "new"
    justification: "<why an update to an existing skill was not possible>"
    drafted_content: |
      <full SKILL.md content>
  - target_path: ".agents/skills/<existing>/SKILL.md"
    class: "skill"
    change_type: "update"
    drafted_content: |
      <the specific lines/section to add — not the full file>
  - target_path: ".agents/skills/<existing>/SKILL.md"
    class: "skill"
    change_type: "update"
    correction: true
    replaces: "<the stale guidance being corrected — quoted closely enough to locate it>"
    drafted_content: |
      <the corrected lines only — exactly what the file should say instead>
  - target_path: "AGENTS.md"
    class: "memory"
    change_type: "update"
    drafted_content: |
      <the fact to add, in AGENTS.md's existing style>

tooling_issues:
  - title: "[self-reflect-tooling] <short-rule-slug>"
    description: "<the deterministic pattern to enforce and why>"
    acceptance_criteria: "<what the rule must catch / how it is verified>"

summary:
  - category: user-correction
    evidence: user-validated
    class: skill
    signal: "<paraphrased description of what happened>"
    rule: "<the imperative rule>"
    target: ".agents/skills/<name>/SKILL.md"
```

**Example output** (two skill/memory changes only because there are two
independent user corrections; otherwise keep a single change):

```yaml
changes:
  - target_path: ".agents/skills/languages-python/SKILL.md"
    class: "skill"
    change_type: "update"
    drafted_content: |
      - Use `uv sync` for dependency installation in all Python projects. Never use `pip install` directly.
  - target_path: "AGENTS.md"
    class: "memory"
    change_type: "update"
    drafted_content: |
      - The staging deploy service requires the `X-Faire-Env` header; requests without it 403 silently.

tooling_issues:
  - title: "[self-reflect-tooling] ban-process-env-outside-config"
    description: "Every session re-learns that env vars must be read through config/env.ts; a lint rule enforces it deterministically."
    acceptance_criteria: "ESLint rule flags process.env references outside src/config/**; passes on the config module."

summary:
  - category: user-correction
    evidence: user-validated
    class: skill
    signal: "Agent used pip install; user corrected to uv sync, explaining all projects use uv"
    rule: "Use uv sync for dependency installation, never pip install"
    target: ".agents/skills/languages-python/SKILL.md"
  - category: user-correction
    evidence: user-validated
    class: memory
    signal: "Agent omitted the required env header on staging calls; user stated every staging request must send X-Faire-Env"
    rule: "Send the X-Faire-Env header on all staging deploy-service requests"
    target: "AGENTS.md"
```

If no learnings survive filtering and dedup, do not produce this structure — respond with
"No persistable learnings from this session (default no-op)." (or the already-captured
variant when that is the only reason) and stop.

## Quality Gates

Before returning output, verify:

- [ ] Default bias held: if the case for a skill/memory change is borderline, output a no-op instead of a thin PR
- [ ] Every skill/memory `changes` entry is `user-validated` (no `unvalidated` or outcome-only docs updates)
- [ ] At most one skill/memory change unless ≥2 independent user corrections each clear every filter
- [ ] No change merely restates or reinforces already-correct `AGENTS.md`/skill guidance the agent ignored
- [ ] No change encodes requester process taste (stacking style, doc aggressiveness, aesthetics) as team policy
- [ ] Every learning is classified `skill` / `tool` / `memory` / `noise` and routed to its destination
- [ ] No `tool` learning was written as a skill — deterministically-enforceable patterns become `tooling_issues`
- [ ] No `memory` fact created a new skill or a new top-level directory
- [ ] Every `change_type: "new"` entry has a `justification`, and its evidence is `user-validated`
- [ ] Every proposed rule is **actionable**, **general**, **substantive**, and **team-standard**
- [ ] An agent with no history in this area would hit the situation and act differently — nothing depends on knowing what happened here
- [ ] Drafted content states the rule, not the investigation behind it, and states it in one place
- [ ] Drafted skill/memory content would still be useful after the session's cleanup or migration finishes — not a playbook for finishing that cleanup
- [ ] No proposed rule silently **contradicts** an existing skill instruction — a `user-validated` contradiction is drafted as a `correction: true` update that fixes the stale guidance in place; any other contradiction is dropped
- [ ] Every anti-pattern is a single clearly-labeled bad→good pair attached to a non-obvious rule — never a bare negative example, never included for self-explanatory rules
- [ ] No source refs, PR links, or attribution in drafted content — provenance belongs in the PR body only
- [ ] Every `tooling_issues` title uses the `[self-reflect-tooling] <short-rule-slug>` format, and no GitHub issue lookup was performed — dedup used only this repo's contents
- [ ] Every `correction: true` entry is `user-validated` and carries a `replaces` field; its `drafted_content` holds only the replacement text
- [ ] New skills have a `description` that would realistically trigger in relevant scenarios
- [ ] The drafted content is **minimal** — no unnecessary additions
- [ ] No raw transcript content in the output — all signals are paraphrased

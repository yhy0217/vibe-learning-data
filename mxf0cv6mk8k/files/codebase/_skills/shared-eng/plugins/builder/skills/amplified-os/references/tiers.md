# The Complexity Tier Framework

**Parent skill:** [`../SKILL.md`](../SKILL.md) — read that first for when this reference applies.

---

## What a tier measures

> Complexity tiers are determined by **cross-pod, design, and product complexity — not
> technical complexity.**

This is the single most misapplied rule in the OS, and the one a classifier is most likely to
get wrong. A technically hard project that requires no cross-functional coordination stays
**Tier 1**. Technical complexity is handled by separate function-specific processes — tech
lead consultation, engineering design review, the engineering design doc — never by raising
the tier.

Concretely, none of these are tier signals on their own: number of files touched, a database
migration, a tricky algorithm, a large refactor, or a long estimate. All of these are:
another pod's surface, a new UX pattern, a precedent-setting decision, strategic risk, or a
non-EPDD function needing to weigh in.

---

## Tier definitions

### Tier 1 — Independent

**Ship it.** Any builder can be Project DRI. Single surface, single pod, existing UX
patterns, no cross-pod dependencies. The builder moves independently with lightweight
checkpoints.

**Signals:** no Tier 2 or Tier 3 signal is triggered. Tier 1 is the default for
straightforward work — an existing pattern, a single surface, a single pod, and no new design
decisions.

### Tier 2 — Dynamic

**XFN alignment needed.** The builder leads, but cross-functional alignment is required at
defined checkpoints. PM and Design aren't required to drive, but they must be aligned at each
checkpoint.

**Signals — any of:**

- New or ambiguous UX pattern, surface, or algorithm changes (e.g. the design can't be drawn
  100% from Slate)
- Simple cross-pod dependencies
- Multiple and/or fragile surfaces
- Multiple pods or pillars

...and no Tier 3 signal is triggered.

### Tier 3 — Orchestrated

**PM-anchored, full XFN involvement.** PM drives.

**Signals — any of:**

- Strategic or reputational risk
- Two or more non-EPDD functions meaningfully involved (F&S, Marketing, Sales, Ops, Legal,
  Risk, Tax)
- Complex cross-pod dependencies

If the _problem definition_ is unclear, the project should be rejected at kickoff — **not**
escalated to Tier 3. Ambiguity is not a tier signal; it is a reason to send work back to
grooming.

Tier 3 projects should already be on pod roadmaps from planning. A 🔴 at a Tier 3 kickoff
means something went wrong upstream.

---

## Proposing a tier

Tier assignment is a **human decision** made jointly by pod leads at backlog grooming, led by
PM, with input from Design (UX complexity) and EM (technical feasibility). A skill's job is to
propose a tier with its reasoning and let the user correct it — never to assign one silently.

Use these three questions, taken from the design review process for product engineers. **If
any answer is yes, the work is at least Tier 2:**

1. Am I introducing a new UX pattern or a bespoke solution outside of Slate?
2. Am I making a decision that sets a precedent for other engineers, or touching a shared,
   fragile, or high-traffic surface?
3. Am I working on a surface owned by another pod?

Then check for Tier 3: strategic or reputational risk, 2+ non-EPDD functions, or complex
cross-pod dependencies.

**Bias:** Tier 1 is the default. But note the observed failure mode — _most mis-tiers are a
Tier 2 mislabeled as a Tier 1_. So when a Tier 2 signal is genuinely present, name it rather
than rounding down. When the answer is honestly unclear, say so and ask; do not guess.

The [Surfaces
directory](https://app.notion.com/p/3532efb5c25a8155991ac2c489ce36df) is the tool for
answering questions 2 and 3 — use it to count impacted surfaces, identify whether each is
Clean or Fragile, and determine which pods need to be involved.

**Escalation:** if pod leads disagree on the tier, escalate to pillar leads.

---

## Re-tiering mid-project

Tier assignment can change, and doing so is a normal call rather than a failure. Solution
clarity improves as work proceeds — particularly around UX patterns that weren't understood
at kickoff.

When a re-tier happens: pod leads agree on the new tier, agree which checkpoints are now
needed, and any reviewer required at the new tier who wasn't involved earlier is looped in
**before proceeding**.

Triggers a skill should watch for:

- **Scope increase.** Adding meaningful new surface area or complexity mid-project is a tier
  re-evaluation. If the addition would have triggered a higher tier at kickoff, re-kickoff at
  that tier before proceeding.
- **Tech Lead flags architectural implications** at Direction review that weren't surfaced at
  kickoff — for Tier 3, treat as a re-tier signal and revisit the checkpoint plan.
- **UX complexity beyond the builder** is revealed at Direction or Solution review — pods
  should consider switching the project to a designer to drive.
- **Top 8 review is requested** for Tier 1 or Tier 2 work. That work should not require Top 8
  review; if pod leads think it does, reclassify to Tier 3.

**Scope reductions** are not a re-tier. Cutting scope to hit a timeline is the Project DRI's
call; pod leads are informed the same day and no gate is required.

---

## Learning XPs

A Learning XP is a formal fast track for testing a hypothesis without full design rigor. In
exchange for that speed the team commits to two things:

1. Roll back post-XP if the experience doesn't meet the design bar.
2. If the hypothesis is proven, return to **Checkpoint 3 (Solution)** for a proper solution
   pass before relaunching.

A Learning XP is not a path to permanently shipping a half-finished feature. Checkpoint 5 is
elevated in importance for these: the review must explicitly answer _did this prove the
hypothesis?_ A yes earns a Solution pass to achieve final polish and ship; a no returns the
idea to the backlog or closes it.

Record the Learning XP commitment in the Kickoff artifact's checkpoint plan.

---

## Decision rights

When a row below names a role (Project DRI, Design DRI, PM, Tech Lead, pod / pillar lead),
resolve the specific person via [`people-and-ownership.md`](people-and-ownership.md) — do not
guess from Linear team membership alone.

| Decision                           | DRI                              | Escalation                                            |
| ---------------------------------- | -------------------------------- | ----------------------------------------------------- |
| Idea routing                       | Submitter → system routing       | Pod PM if disputed                                    |
| Tier assignment                    | Pod leads jointly, led by PM     | Pillar leads if disagreement                          |
| Problem definition quality (CP1)   | Project DRI for T1/T2, PM for T3 | Pillar PM lead                                        |
| Experience direction (CP2)         | Design DRI                       | PM for scope/strategy; Design Director for experience |
| Technical approach (CP2)           | Tech Lead                        | EM → Pillar Eng lead                                  |
| Scope trade-offs in flight (CP2/3) | Project DRI                      | EM for Tier 1/2; PM for Tier 3                        |
| Launch / no-launch (CP4)           | Project DRI + pod leads          | Pillar leads → Sanjay/Tim for Tier 3                  |

**In-flight technical trade-offs:** Tech Lead recommends, Project DRI decides. For Tier 3, PM
must be in the loop _before_ the decision, not informed after.

**Design direction pivots at 80%+:** if the solution at Solution review is materially
different from what was approved at Direction review, treat it as a re-submission at
Checkpoint 2 rather than proceeding. Late pivots that skip this step are one of the most
common sources of rework.

**Coordination altitude:** coordination should match the decision's altitude. Project
DRI-level execution questions → DRIs coordinate directly. Pod-level strategy or roadmap
questions → PMs coordinate. Pillar-level investment or OKR questions → pillar leads
coordinate.

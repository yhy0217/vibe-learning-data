# Project Type

**Parent skill:** [`../SKILL.md`](../SKILL.md).

> The **kind of investment** — not complexity tier, and not the issue `Type` namespace
> (`Idea` / `Feature` / `Bug` / …).

Tier answers "how much XFN coordination?"; project type answers "what kind of bet is this?".
The axes are independent. Label names live in [`linear-conventions.md`](linear-conventions.md);
IDs in `../../linear-mcp/references/amplified-projects.md`.

## Definitions

### Feature

**Ships new user-facing capability.** Signals: new UX, new workflow, new capability on an
existing surface, a Learning XP testing a customer-facing hypothesis.

### Quality

**Fixes defects, reliability, or performance of something that already exists.** Signals: bug
clusters, error-rate / latency goals, polish of an existing experience — no new capability.

### KTLO

**Keep-the-lights-on maintenance with no intended change in capability.** Signals: dependency
upgrades, runbooks, monitoring/alerting, incident follow-ups that do not change product
behaviour. Bug fixes that restore incorrect behaviour are **Quality**, not KTLO.

### Foundational

**Builds platform or infrastructure other teams will build on.** Signals: shared libraries,
service extraction, CI/CD or build improvements, platform APIs. Customer value _now_ →
Feature; future velocity → Foundational.

### Ongoing

**A continuing workstream with no single completion date.** Rare for Idea promotion —
Amplified projects expect checkpoints and a launch. Prefer Feature / Quality / Foundational /
KTLO when promoting Ideas.

## Proposing

A **human decision** at backlog grooming, alongside the tier. Propose with reasoning; never
assign silently.

1. New user-facing capability? → **Feature**
2. Fix or harden something that exists? → **Quality**
3. Operational maintenance, no capability change? → **KTLO**
4. Primary customer is other builders / platform? → **Foundational**
5. No completion date? → **Ongoing**

**Bias:** for Ideas from `/idea`, **Feature** is the default. Name another type when the brief
clearly is not shipping new capability. When unclear, ask — do not guess. Do not raise the
tier because the work is Foundational, and do not pick Foundational because it is technically
hard.

**Decision rights:** pod leads jointly, led by PM; escalate to pillar leads if they disagree.
Confirm type with tier on Accept (bootstrap). The Linear project label is authoritative once
the project exists.

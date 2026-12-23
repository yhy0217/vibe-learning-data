# Linear Conventions at Faire

**Parent skill:** [`../SKILL.md`](../SKILL.md) — read that first for when this reference applies.

Linear is the **single source of truth** for project status, reviews, decisions, and
learnings, from raw idea through launch, for every tier.

---

## Work item hierarchy

| Linear entity  | How Faire uses it                                                             |
| -------------- | ----------------------------------------------------------------------------- |
| **Initiative** | Auto-created from OKRs. Workspace-level, half-year duration.                  |
| **Project**    | A project or workstream, typically mapped to a KR. The main unit of tracking. |
| **Issue**      | Any task or unit of work. Also used for new idea submission.                  |

Teams mirror the pillar/pod structure: pillars are top-level teams, pods are sub-teams. Most
projects and work belong to **pod-level** teams.

Projects are created **early** — when pod leads advance an Idea during `/groom-ideas`. Expect
them to be numerous and often early-stage.

**Single DRI per project, per issue.** No co-leads. Every project has a `Lead`; if you create
a project, you are the Lead and you are on the hook for driving it or handing it to someone
who can.

---

## Project status

Workspace-level configuration — the same seven statuses for every project at Faire.

| Status          | Meaning                                                                        |
| --------------- | ------------------------------------------------------------------------------ |
| **Grooming**    | Needs more grooming/definition before being picked up                          |
| **Backlog**     | Accepted, not yet scheduled; well-defined enough to be picked up               |
| **Planned**     | Committed to a specific timeline (cycle, half, quarter)                        |
| **In Progress** | Active work — problem definition, design exploration, building, all of it      |
| **Launched**    | Shipped to a measurable population (XP, beta, partial rollout), gathering data |
| **Done**        | Fully launched and post-evaluation; closed                                     |
| **Canceled**    | Discontinued; the "why" lives in the project comments or final update          |

**Status is not phase.** A project "In Progress" may be doing problem definition, design, or
post-launch tweaks. Do not overload project status to express which checkpoint is active —
that is what the checkpoint issues are for.

Linear does not enforce transitions. The DRI moves the project truthfully.

**Mapping the lifecycle onto status:**

| Lifecycle stage                        | Project status |
| -------------------------------------- | -------------- |
| Idea submitted, awaiting triage        | `Grooming`     |
| Groomed and tiered, not yet sequenced  | `Backlog`      |
| Sequenced into a cycle/half            | `Planned`      |
| Kickoff onward through implementation  | `In Progress`  |
| Shipped to a measurable population     | `Launched`     |
| XP review complete, next steps decided | `Done`         |

---

## Issue status

Team-level configuration, but the default reference set is used everywhere. The workflow is
**intentionally function-agnostic** — "In Progress" covers coding, designing in Figma,
drafting a doc, or executing a spec; "In Review" covers PR review, design crit, or doc review.

| Status          | When to use                                                         |
| --------------- | ------------------------------------------------------------------- |
| **Triage**      | Incoming from other teams or integrations                           |
| **Backlog**     | Accepted, awaiting scheduling                                       |
| **Todo**        | Scheduled, not yet started                                          |
| **In Progress** | Active work of any kind                                             |
| **In Review**   | Awaiting review of any kind — this is how a checkpoint is requested |
| **Done**        | Verified and complete                                               |
| **Canceled**    | Discontinued or won't do                                            |
| **Duplicate**   | Duplicate of another issue                                          |

**GitHub PR automation** (per-team): branch name copied → `In Progress`; PR opened → `In
Review`; PR merged → `Done`. Implementation issues published by Builder rely on this — do not
hand-manage their status once a branch exists.

**Non-engineering work** transitions manually: DRI moves Todo → In Progress on start, → In
Review when posting for review, and the reviewer moves → Done on acceptance or back to In
Progress if changes are needed.

**Agent-executed work** looks like regular work. The agent is the assignee, and it moves
status through the same workflow: picks up Todo, moves to In Progress, opens a PR (→ In
Review), merges (→ Done).

---

## Labels

Labels must be **unique across the entire workspace**. Project labels and issue labels are
separate namespaces.

**Never create a label from a skill.** Resolve by exact name; if a required label is missing,
that is a manual, out-of-band team decision — report it and continue without the label rather
than inventing one.

### Project labels

| Group          | Values                                                                |
| -------------- | --------------------------------------------------------------------- |
| `Tier`         | `Tier 1 - Independent` · `Tier 2 - Dynamic` · `Tier 3 - Orchestrated` |
| `Project type` | `Feature` · `Quality` · `KTLO` · `Foundational` · `Ongoing`           |
| —              | `Amplified` — enables automatic checkpoint-issue setup                |

Choosing a tier or project type: [`tiers.md`](tiers.md), [`project-types.md`](project-types.md).
Applying labels and Autobot trigger: `../../linear-mcp/references/amplified-projects.md`.

### Issue labels

| Group               | Values                                                                                               |
| ------------------- | ---------------------------------------------------------------------------------------------------- |
| `Type`              | `Idea` · `Feature` · `Bug` · `Tech Debt` · `UX Debt` · `Research` · `Exploration` · `Chore` · `Task` |
| `Review checkpoint` | `Kickoff` · `Design direction` · `Design solution` · `Pre-launch` · `Next steps`                     |
| —                   | `Design` — required on every design issue for the review queue to work                               |
| —                   | `Amplified` — carried by automation-created checkpoint issues                                        |

**Reserved names — never use as labels:** `assignee`, `cycle`, `effort`, `estimate`, `hours`,
`priority`, `project`, `state`, `status`.

---

## Cross-pod work

Cross-pod deliverables are **multi-team projects** — a single Linear project with multiple
teams attached, laddering to whichever pod's KR most directly owns the work.

- **Single Project Lead**, from the lead pod or designated by the collaborating teams.
- **Issues belong to exactly one team** (a Linear constraint). Pick the team by who is doing
  the work, not who owns the surface.
- **Use sub-issues** to split work across pods when one chunk needs design _and_ engineering
  _and_ data work, assigning each sub-issue to the right pod's team.
- There is no "Cross-Pod" label — the multi-team project pattern covers it.

---

## Cycles, estimation, initiatives

- **Cycles** live at the pod (leaf) team level and are opt-in. Defaults for pods that opt in:
  6-week duration, 0-day cooldown, auto-add active issues on, 3 future cycles.
- **Estimation** is off by default; issue count is the proxy. If a pod opts in, it picks one
  scale (Fibonacci or T-shirt) and sticks with it. An estimate at the top of the scale (13 or
  XL) means the issue should be broken down.
- **Initiatives** are workspace-level and auto-populated from OKRs (pillar → pod half OKR →
  objective → KR). Do not create initiatives for cross-pod themes or permanent workstreams.

Do not set cycles or estimates from a skill unless the user explicitly asks — both are
pod-level opt-ins.

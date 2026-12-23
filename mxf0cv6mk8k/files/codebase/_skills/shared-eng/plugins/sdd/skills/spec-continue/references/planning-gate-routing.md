# spec-continue — Artifact-1 planning-gate routing (Section C0)

**Parent skill:** `../SKILL.md` — this file holds the full **Section C0** routing (artifact-1 planning gate). Follow **`../SKILL.md`** for Sections A/B/C shells and all prompts not duplicated here.

---

## C0. ARTIFACT-1 PLANNING GATE (asked once, before Section C's question)

**Purpose:** Give the user a chance to wire this spec into external planning tracking (Linear or Notion) right after the first gate-worthy artifact — "artifact-1" — is done, before spec-continue offers to draft the next one. This is separate from the local PRD/FRD/EDD/Tasks artifact order in `../SKILL.md` (which is unchanged) — it only tracks whether the _planning-gate_ question has been asked for this spec.

**Artifact-1, by type** (matches `spec-linear-sync` / `spec-notion-sync`'s Planning Gates Context — do not diverge):

| `type`                 | Artifact-1 | Condition to check this section                           |
| ---------------------- | ---------- | --------------------------------------------------------- |
| `product_feature`      | `prd.md`   | `NEXT_ARTIFACT == "frd"` and `{spec_dir}/prd.md` exists   |
| `technical_initiative` | `edd.md`   | `NEXT_ARTIFACT == "tasks"` and `{spec_dir}/edd.md` exists |

No gate for `quick_change` or any other type/transition — skip straight to Section C.

**Condition:** Same READY gate as Section C (`BLOCKING_ISSUE == "NONE"` and `MAJOR_COUNT == 0` and `MINOR_COUNT == 0`) **and** the artifact-1 row above matches for this spec's `type`.

**Gate state:** read `{spec_dir}/.local/planning-gate.json` (if present; schema `{"choice": "linear"|"notion"|"skip", "resolved": true|false}`).

- **File does not exist** → this is the first time artifact-1 has completed for this spec. Ask the question below.
- **`resolved: true`** → already handled (any choice). Skip this section entirely, go straight to Section C.
- **`resolved: false` and `choice: "linear"`** → a Linear sync was started but not yet approved. Read `{spec_dir}/.local/linear/planning-sync.json` (written by `spec-linear-sync`) and check `docs.{ARTIFACT1_UPPER}.approve_issue.state`:
  - `"Done"` or `"overridden"` → `mkdir -p {spec_dir}/.local` then write `{"choice": "linear", "resolved": true}` to `planning-gate.json`, then continue to Section C in this same turn.
  - Anything else (pending, missing, or the file doesn't exist) → do not re-ask; show:

    ```text
    Stopped: waiting on Approve {ARTIFACT1_UPPER} to be marked Done in Linear (or an explicit override) before suggesting {NEXT_ARTIFACT}.
    Re-run /spec-continue after it's Done, or re-run /spec-linear-sync to check or override the gate.
    ```

    Then **STOP** — do not proceed to Section C.

**Otherwise (no gate state, or a prior state that isn't `resolved: true`/pending-linear)** — ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or ask-user-question skill. Do NOT print as plain text — wait for user response.

```yaml
question: "{ARTIFACT1_UPPER} passed validation. Set up planning gates before continuing?"
header: "Planning Gates"
multiSelect: false
options:
  - label: "Setup Linear Planning gates now"
    description: "Create/reuse a Linear project + Planning milestone, then gate {ARTIFACT1_UPPER} with Draft/Approve issues (invokes /spec-linear-sync)"
  - label: "Notion Spec registry"
    description: "Point to the SDD Spec registry template + reviewer table; does not auto-advance"
  - label: "Skip (local-only)"
    description: "Continue the existing local-only flow — no external planning gate"
```

**Based on user's answer:**

- **"Setup Linear Planning gates now"**:
  - If invoking the skill fails because `spec-linear-sync` is not installed, tell the user:

    ```text
    Linear thin sync skill (spec-linear-sync) is not installed — set up the Notion registry instead, or skip for now.
    ```

    then re-ask this question with only the "Notion Spec registry" and "Skip (local-only)" options.

  - Otherwise invoke:

    ```text
    Skill(skill="spec-linear-sync")
    ```

  - After it returns, read `{spec_dir}/.local/linear/planning-sync.json` (if present) and check `docs.{ARTIFACT1_UPPER}.approve_issue.state`:
    - `"Done"` or `"overridden"` → `mkdir -p {spec_dir}/.local` then write `{"choice": "linear", "resolved": true}` to `planning-gate.json`, then continue to Section C in this same turn.
    - Anything else → `mkdir -p {spec_dir}/.local` then write `{"choice": "linear", "resolved": false}` to `planning-gate.json`, then **STOP**:

      ```text
      Stopped: waiting on Approve {ARTIFACT1_UPPER} to be marked Done in Linear (or an explicit override) before suggesting {NEXT_ARTIFACT}.
      Re-run /spec-continue after it's Done, or re-run /spec-linear-sync to check or override the gate.
      ```

- **"Notion Spec registry"**:
  - `mkdir -p {spec_dir}/.local` then write `{"choice": "notion", "resolved": true}` to `planning-gate.json`.
  - Show:

    ```text
    SDD Spec registry: https://app.notion.com/p/faire/SDD-Spec-registry-39c2efb5c25a80e88b6be1a1a30a2c73
    Template: New → New SDD initiative — https://app.notion.com/p/faire/39c2efb5c25a8043ab6ceea08d7722b6

    Reviewers for {ARTIFACT1_UPPER}: {reviewer row for this doc — PRD: PM yes, design optional; EDD: PM no, design review, eng yes — per spec-notion-sync's Planning Gates Context}

    This does not auto-advance. Re-run /spec-continue when ready to create {NEXT_ARTIFACT}.
    ```

  - **STOP** — do not proceed to Section C this turn.

- **"Skip (local-only)"**:
  - `mkdir -p {spec_dir}/.local` then write `{"choice": "skip", "resolved": true}` to `planning-gate.json`.
  - Continue immediately to Section C in this same turn — existing flow unchanged.

- **"Other"** → Ask user what they want to do.

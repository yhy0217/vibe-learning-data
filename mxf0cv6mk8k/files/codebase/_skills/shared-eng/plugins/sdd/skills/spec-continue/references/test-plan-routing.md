# spec-continue — Test plan / `test-spec.md` routing

**Parent skill:** `../SKILL.md` — this file holds **only** routing added for **`test-spec.md`** and **`spec-testplan`**. Follow **`../SKILL.md`** for sections **A / B / C** shells and all prompts not duplicated here.

---

## Evaluation order

**A** (blocked) → **B** (quality WARN) → **C** (next core artifact) → **D0** ( **`test-spec.md`** missing after tasks ) → **D** (implementation-ready message). Skip sections that do not apply.

---

## § A — STALENESS and `test-spec.md`

**STALENESS row for “Use these values” in parent § A:** `STALENESS` → message: `Found {STALENESS_COUNT} stale artifact(s). May not reflect latest requirements.`; **recommended fix depends on which files are stale** (see **Staleness fix routing** below).

### Staleness fix routing

Inspect validation output for **stale filenames** (paths under the spec directory):

- **`test-spec.md`** only (upstream PRD/FRD/EDD changed): **`Skill(skill="spec-testplan")`** — regenerate the test plan in **`test-spec.md`** from sources in **`{spec_dir}`**.
- **`prd.md`**, **`frd.md`**, **`edd.md`**, or **`tasks.md`**: **`Skill(skill="spec-draft", args="<type>")`** where **`<type>`** is **`prd`**, **`frd`**, **`edd`**, or **`tasks`** matching the stale file.
- **Both** core artifacts and **`test-spec.md`**: refresh **core** artifacts first with **`spec-draft`**, re-run **`/spec-continue`**, then **`spec-testplan`** if **`test-spec.md`** is still stale.

There is no **`spec-draft`** entry for test specs — **`test-spec.md`** is always produced or refreshed via **`spec-testplan`**.

### Yes fix (STALENESS)

When the user chooses **"Yes, fix it now"** and `BLOCKING_ISSUE` is **`STALENESS`** — use **Staleness fix routing** above ( **`spec-testplan`** vs **`spec-draft`** , not always spec-draft):

```text
Resolving blocking issue...
Skill(skill="spec-testplan")   # when test-spec.md is the (or a) stale artifact to refresh
```

or

```text
Resolving blocking issue...
Skill(skill="spec-draft", args="{stale-artifact-type}")
```

---

## § B — WARN: "Proceed to next action" when `NEXT_ARTIFACT == "none"`

Under **§ B** in **`../SKILL.md`**, when the user chooses **"Proceed to next action"**, show advancing output, then route:

**When `NEXT_ARTIFACT != "none"`:**

```text
Proceeding with {MAJOR_COUNT} major, {MINOR_COUNT} minor issues noted. Address later with /spec-validate --fix.

Creating {NEXT_ARTIFACT}...
[auto-executes /spec-draft {NEXT_ARTIFACT}]
```

**When `NEXT_ARTIFACT == "none"`** (core artifacts already complete — including **`tasks.md`**): do **not** invoke **`spec-draft`**. Run **§ D0** in this reference file (post-tasks **`test-spec.md`** gate). **Structured prompt (required):** use the same **`ask-user-question`** pattern as **§ D0** — AskUserQuestion (Claude Code), AskQuestion (Cursor), or the fallback flows in **`ask-user-question`** SKILL — with **§ D0’s YAML options**. **Do not** substitute a vague chat suggestion or expect the user to run **`/spec-testplan`** unprompted. If **`{spec_dir}/test-spec.md`** already exists, skip **§ D0** → **Section D** in **`../SKILL.md`**.

---

## § D0 — POST-TASKS — Test plan (`test-spec.md`)

**Condition:** `NEXT_ARTIFACT == "none"` and **`{spec_dir}/tasks.md` exists** and **`{spec_dir}/test-spec.md` does NOT exist** and this run is **not** blocked by Section A in **`../SKILL.md`**.

**When to evaluate:** After Section B if the user chose **"Proceed to next action"** with `NEXT_ARTIFACT == "none"`, or when Section B and Section C **do not apply** because validation has **`BLOCKING_ISSUE == "NONE"`** and **`MAJOR_COUNT == 0`** and **`MINOR_COUNT == 0`** and **`NEXT_ARTIFACT == "none"`** (i.e. you would otherwise go straight to Section D).

Ask interactively using AskUserQuestion (Claude Code), AskQuestion (Cursor), or the **`ask-user-question`** skill (**Presenting Questions** — including markdown fallback when no tool). **Do not** dump options as plain prose without waiting for a selection — that leaves users without a clear click/reply path.

```yaml
question: "Tasks are ready. Generate test-spec.md (test plan) from PRD/FRD/EDD in this spec directory?"
header: "Test plan"
multiSelect: false
options:
  - label: "Yes, run spec-testplan (Recommended)"
    description: "Create test-spec.md next to your other spec artifacts"
  - label: "Skip for now"
    description: "Continue to implementation-ready messaging; add test-spec.md later with /spec-testplan"
```

**Based on user's answer:**

- **"Yes, run spec-testplan"** →

  ```text
  Skill(skill="spec-testplan")
  ```

  Use `{spec_dir}` and on-disk **`prd.md` / `frd.md` / `edd.md`** as inputs per **`spec-testplan`** SKILL. After the skill completes, remind the user to add YAML **`references:`** in **`test-spec.md`** (to **`prd.md`**, **`frd.md`**, **`edd.md`**) if not already present so **`spec-validate`** can track staleness.

- **"Skip for now"** → Continue to **Section D** in **`../SKILL.md`** (include a one-line note that **`test-spec.md`** can be added later with **`spec-testplan`**).

**If `test-spec.md` already exists:** Skip **§ D0** entirely → **Section D** in **`../SKILL.md`**.

---

## § D — Completion gate and `test-spec.md` display

### Condition (Section D in parent)

**Condition:** `NEXT_ARTIFACT == "none"` and **§ D0** has been **skipped or completed** ( **`test-spec.md` exists**, or the user **skipped** generating it in D0, or **`tasks.md` is missing** — in which case D0 does not apply).

### Display rules

When rendering the **All artifacts ready** line in Section D templates in **`../SKILL.md`**:

- **`type == "product_feature"`:** When **`{spec_dir}/test-spec.md`** exists, append **`✓ test-spec.md`** to the **All artifacts ready** line.
- **`type == "technical_initiative"`:** When **`test-spec.md`** exists, append **`✓ test-spec.md`** to the **All artifacts ready** line.
- **`type == "quick_change"`:** When **`test-spec.md`** exists, append **`✓ test-spec.md`** to the **All artifacts ready** line.

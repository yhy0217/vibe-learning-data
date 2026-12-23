# Spec Explore — Question Reference

Questions asked during the `spec-explore` skill. All follow the ask-user-question skill pattern.

---

## Q0a: Repository Paths (only when needed)

**When:** A repo was inferred as needed from EDD/FRD but its path is not in the per-spec `.explore.json` cache.

**Do NOT ask proactively.** Only ask for repos that were inferred AND are not cached.

**Ask only for the missing repos**, in a single message:

```text
I need the local path for the following repos to explore them
(inferred from EDD/FRD — not in cache):

  {repo_1}:
  {repo_2}:

Tip: run `cd <repo-dir> && pwd` to get the full path.
Type "skip" to exclude a repo.
```

Save confirmed paths to `.explore.json`. If user skips a repo, omit its key and note it as unavailable in the handoff summary.

---

## Q0b: Findings Confirmation

**When:** After exploration subagent(s) complete and findings are presented.

```yaml
question: "Do these findings look accurate? Any corrections needed?"
header: "Findings"
multiSelect: false
options:
  - label: "Looks accurate, proceed (Recommended)"
    description: "Write EXPLORATION.md with these findings"
  - label: "Some corrections needed"
    description: "Clarify or correct specific findings before writing"
  - label: "Investigate further"
    description: "Dig deeper into a specific area before writing"
```

---

## Q0c: Deep Dive (Conditional)

**When:** User selects "Investigate further" in Q0b, or findings are incomplete.

```yaml
question: "Which area needs deeper investigation?"
header: "Deep Dive"
multiSelect: false
options:
  - label: "{Area 1} — {brief reason it needs more investigation}"
    description: "Re-run exploration focused on this area"
  - label: "{Area 2} — {brief reason}"
    description: "Re-run exploration focused on this area"
  - label: "Something else"
    description: "Describe what to investigate"
```

---

## Q0d: Spec Challenge (Conditional)

**When:** Exploration findings show friction with existing spec artifacts (spec proposes something that conflicts with codebase reality).

```yaml
question: "Exploration found friction with the current spec. How do you want to proceed?"
header: "Spec Friction"
multiSelect: false
options:
  - label: "Proceed — note friction in EXPLORATION.md"
    description: "Continue without changing spec artifacts now. Revisit during EDD/FRD."
  - label: "Adjust spec first"
    description: "Run /spec-draft to revise conflicting artifacts before proceeding"
  - label: "Investigate further"
    description: "Explore the friction area more deeply before deciding"
```

---

## Design Notes

- Q0a is shown only when a needed repo is not in `.explore.json`. Not shown if all repos are cached.
- Q0b is always shown after exploration completes.
- Q0c and Q0d are conditional — only shown when triggered.
- Never use multi-select for fix/proceed decisions. Multi-select is for issue triage only.
- Mark the recommended option in every question label.

---
name: document-backend-code
description: >
  Generates KDoc and inline comments for an entire Kotlin backend file by
  interviewing the author for intent, and proposes method renames where names
  describe mechanics instead of purpose. Use when the user wants to document a
  file, improve existing documentation in a file, capture the "why" behind code,
  or review a file for documentation gaps. The skill operates at file scope and
  collects per-suggestion approvals before applying any edit.
paths:
  - "**"
metadata:
  id: 1ee9db2a-ff30-4ee4-a6ea-7152e5f0d6a6
  version: 2
  product_area: AI_TOOLS
---

# Document Backend Code

This skill produces inline documentation for a Kotlin backend file grounded in
the principles of _A Philosophy of Software Design_ (Ousterhout). It interviews
the author for intent, then proposes:

- **KDoc** that captures the **why** behind a class, method, or field.
- **Inline comments** at non-obvious lines that explain intent the code itself
  cannot.
- **Method renames** where the current name describes mechanics ("how") and a
  better name would describe purpose ("what" at a logical level).

Method names express the **what**. KDoc expresses the **why**. The two layers
work together — a precise name removes the need for a comment that restates the
implementation.

The skill always works at **file scope**. A single invocation reads one file
end-to-end and reviews every symbol in it.

---

## Inputs

- **FILE_PATH** (required) — absolute path to the Kotlin file to document.

If FILE_PATH is missing, ask the user for it before doing anything else.

---

## Phase 0: Setup (always runs)

### 0a. Read the entire file

Read FILE_PATH in full using the `Read` tool. Build a symbol inventory grouped
by visibility:

- **File-level**: the file itself (file-level KDoc target).
- **Public**: classes, functions, properties marked `public` (or with no
  modifier).
- **Internal**: classes, functions, properties marked `internal`.
- **Private**: members marked `private`.

**Output**: a table of `{symbol_name, kind, visibility, line_range}`.

### 0b. Find usages of public and internal symbols

Spawn an Explore subagent with thoroughness `medium` to find call sites for
every public and internal symbol from 0a across the backend repo. Phrase the
prompt so the subagent returns a structured map: `{symbol_name → [call site
file:line + one-line summary]}`.

The usage map serves two purposes:

1. Grounds the interview in step 1b — when a user describes the "why" of a
   method, the call sites tell you whether their description matches actual
   usage.
2. Locates rename targets in step 1g — every approved rename must update its
   call sites.

**Output**: usage map keyed by symbol name.

---

## Phase 1: File-level, classes, public + internal members (always runs)

Phase 1 reviews the file-level KDoc target plus every public and internal
symbol. Internal symbols are reviewed at the same depth as public symbols —
this codebase commonly uses `internal` to encapsulate logic, and those symbols
benefit from KDoc as much as public ones.

### 1a. Build the gap report

Apply every check defined in `references/ousterhout-checks.md` to each in-scope
symbol. For each violation, create a numbered gap entry:

```text
G<n> | symbol: OrderProcessor.processList
     | check: METHOD_NAME_DESCRIBES_MECHANICS
     | current state: name "processList" describes the data structure being
                      iterated, not the outcome the caller wants.
```

Number gaps sequentially (`G1`, `G2`, …) starting at 1. The numbering carries
through every later step so the user can track a single gap from interview to
approval to applied edit.

**Output**: numbered gap report.

### 1b. Interview the author

For each gap, formulate one question using the **interview template** for that
check (see `references/ousterhout-checks.md`). Each question tag-prefixes its
gap ID, e.g. `[G3] What outcome does processList produce for the caller?`.

Group questions into `AskUserQuestion` calls — pack as many questions into a
single call as the tool's per-call cap allows, then start a new call for the
next batch. Each question stands alone with its own answer, so the user can
address gaps in any order within a batch.

**Output**: filled intent record per gap: `{gap_id → user_answer}`.

### 1c. Generate suggestions

For every gap with an intent answer, generate a concrete suggestion. Place
each suggestion in exactly one of three buckets:

- **Bucket A — KDoc**: new or revised KDoc on a class, method, or property.
  KDoc captures the why, the contract, preconditions, and any non-obvious
  consequence of violation.
- **Bucket B — Inline comment**: a comment placed at a specific line where
  the intent is non-obvious from the code (e.g. an unusual algorithm choice,
  a defensive copy, an intentionally swallowed exception).
- **Bucket C — Method rename**: an old → new name pair, with a one-line
  rationale tying the new name to the user's stated purpose.

Hidden-coupling findings (check `HIDDEN_COUPLING` from the reference doc) are
surfaced as a separate **informational summary** at the end of step 1c. They
receive no approval gate and produce no automated edit. The skill is for
documentation; coupling is a design problem the author addresses separately.

**Output**:

- Suggestion list: `[{gap_id, bucket, proposed_change, rationale}]`.
- Informational summary: `[{symbol, coupling_observation}]`.

### 1d. Present suggestions and informational summary

Print the suggestion list grouped by bucket. Print the informational summary
under its own heading labeled "Hidden coupling — informational, no edits
proposed". This gives the author the full picture before approval starts.

### 1e. Approve each suggestion individually

For every suggestion in buckets A, B, and C, ask one `AskUserQuestion` question
with two options:

- **approve** — apply this suggestion as written.
- **do not include** — skip this suggestion entirely.

Pack as many per-suggestion questions into a single `AskUserQuestion` call as
the tool's per-call cap allows. Each question references its gap ID and shows
the proposed change verbatim, e.g.:

```text
[G3] Approve renaming processList → rebalanceCarts? (12 call sites)
  - approve
  - do not include
```

The informational summary has no approval gate.

**Output**: per-gap approval set: `{gap_id → approve | do not include}`.

### 1f. Apply approved KDoc and inline comments

Apply every approved bucket-A and bucket-B suggestion to FILE_PATH using the
`Edit` tool. Then pause and notify:

> Docs and comment edits applied to <FILE_PATH>. Review the changes and create
> a commit covering only docs and comments. Reply "continue" when ready to
> apply renames.

Wait for the user's "continue" before moving to 1g.

### 1g. Apply approved renames

For every approved bucket-C suggestion:

1. Apply the rename in FILE_PATH using `Edit`.
2. For each call site from the usage map (step 0b), apply the rename in that
   file using `Edit`.

Then pause and notify:

> Rename of <old> → <new> applied to <FILE_PATH> and <N> call sites:
>
> - <call_site_file_1>
> - <call_site_file_2>
> - ...
>
> Review the changes and create a commit covering only renames. Reply
> "continue" when ready to start phase 2 (private members), or "stop" to end
> the skill here.

Wait for the user's response before moving to phase 2.

---

## Phase 2: Private members (optional)

Phase 2 mirrors phase 1 but is scoped to private members. It runs only when
the user replies "continue" at the end of step 1g (or 1f, if no renames were
approved in phase 1).

For private members, a rename can satisfy a gap on its own. When the author's
answer to a `MISSING_KDOC_ON_PUBLIC_OR_INTERNAL_SYMBOL` interview question
describes a single outcome the caller wants, and a method name that expresses
that outcome is achievable, the skill emits a bucket-C rename suggestion only
and skips the bucket-A KDoc suggestion for that gap. When the answer
describes a contract that exceeds what a name can carry (preconditions,
invariants, side effects, alternative behaviors), the skill emits both
suggestions.

### 2a–2g

Repeat steps 1a–1g exactly, scoped to private symbols only. The gap numbering
restarts at `G1` for phase 2 so the user can distinguish the two phases.

The two pause points (after KDoc/comments and after renames) produce two
additional commits on top of phase 1. Squash-on-merge collapses the commits at
merge time, so the per-phase split exists to ease review, not to shape final
history.

---

## Output structure summary

A complete run of this skill produces, in order:

1. Symbol inventory (step 0a).
2. Usage map for public + internal symbols (step 0b).
3. **Phase 1**:
   - Numbered gap report.
   - Interview answers.
   - Suggestion list (buckets A, B, C) + informational coupling summary.
   - Per-suggestion approvals.
   - Edits applied for KDoc and comments → pause for commit.
   - Edits applied for renames + call sites → pause for commit.
4. **Phase 2** (if user continues): same shape as phase 1, scoped to private
   members.

---

## Important rules

- **File scope is the only scope**. Every invocation reads the entire target
  file end-to-end and reviews every symbol in it. To document multiple files,
  invoke the skill once per file.
- **Internal symbols receive the same review depth as public symbols**. The
  reference checks apply identically to both visibilities.
- **Each suggestion is approved individually via `AskUserQuestion`**. Multiple
  questions are batched into a single `AskUserQuestion` call where possible,
  but each gap retains its own question and its own answer.
- **Edits run after approval**. Steps 1f, 1g, 2f, and 2g are the only points
  where this skill modifies files.
- **Hidden coupling produces one entry in the informational summary**.
  Each `HIDDEN_COUPLING` finding adds one line to the informational summary
  printed at step 1d (and 2d for phase 2). The finding's lifecycle ends
  there — interview, bucket assignment, approval, and edit each skip past
  it.
- **Renames go in their own commit**. Steps 1g and 2g pause and wait for the
  user to commit before continuing, keeping doc commits and rename commits
  separate.
- **Method names express the _what_; KDoc expresses the _why_**. When the
  rename alone communicates the outcome the caller wants, the skill emits the
  bucket-C suggestion and skips the bucket-A suggestion for the same gap.

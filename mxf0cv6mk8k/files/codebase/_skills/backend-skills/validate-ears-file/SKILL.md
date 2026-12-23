---
name: validate-ears-file
description: >
  Check a `.ears` requirements file against EARS (Easy Approach to Requirements Syntax) and
  report every malformed requirement with a concrete rewrite. Use this whenever someone asks
  whether a requirement or a `.ears` file is valid EARS, wants a requirements file linted,
  or reviewed for notation, asks "is this valid EARS notation?", "did I use WHERE correctly?",
  "check my requirements syntax", "validate product-requirements.ears", or is about to hand-write
  or hand-edit an EARS requirement. Trigger it even when the user only pastes a single
  requirement rather than naming a file, and even when they say "review" rather than "validate" —
  EARS keyword misuse is easy to miss by eye and this skill catches it. Do NOT use this to check
  whether the CODE satisfies the requirements (that is a requirements-to-code conformance check,
  not a notation check), and do NOT use it to author new requirements from scratch.
paths:
  - "**/*.ears"
  - .agents/feature-guides/ears-notation.md
metadata:
  product_area: AI_TOOLS
  id: 09dd511c-c2e9-4d51-a601-97a0caeaef16
  version: 3
---

# Validate an EARS requirements file

`.ears` files hold product requirements written in EARS notation, a constrained syntax that
makes each requirement atomic and testable. The constraint only pays off if it is actually
honored: a requirement that reads fine in English but misuses a keyword quietly changes what it
promises, and reviewers then argue about the code instead of the requirement.

This skill audits one `.ears` file (or a single pasted requirement) against the grammar and
reports each problem with the corrected text.

**Read `.agents/feature-guides/ears-notation.md` before validating anything.** It is the grammar
this skill enforces — the five patterns, the fixed keyword order, and the deviations that are
deliberate in this repo. Do not validate from memory of EARS; the keyword semantics are narrower
than they look, which is exactly why files drift.

## Core principles

- **Every finding carries a rewrite.** "This misuses `WHERE`" is not useful on its own. Show
  the corrected requirement so the fix is a copy-paste, and preserve the author's wording and
  line-wrapping in it — you are fixing notation, not editorializing on their phrasing.
- **Report, then offer.** Print the report first and offer to apply the rewrites. Do not edit
  the file unprompted; requirement text is a product artifact and the author may accept the
  finding but want different wording. If the user asked in advance for fixes to be applied, or
  approves them, apply them and say which ones you applied.
- **Semantics over shape.** A requirement can satisfy the template and still be wrong — an
  unconditional `SHALL` that a later requirement contradicts is the most damaging defect in a
  requirements file, and no regex catches it. Always run the cross-requirement checks.
- **Validate; do not edit.** Report only what makes a requirement invalid EARS,
  self-contradictory, or untestable. Voice, word choice, subject naming, and redundancy are the
  author's call — a finding there is an opinion wearing a severity label, and acting on it churns
  the file without making it more correct. This repo also deliberately tolerates coordinated
  `SHALL x and SHALL NOT y` responses and compound conditions; neither is a finding.
- **Never renumber.** IDs are cited from code comments, PR threads, and tests. Report duplicate
  or missing IDs; never fix them by resequencing the file.

## Workflow

### 1. Resolve the target

The user names a file, pastes one requirement, or points at a directory. Resolve to exactly one
`.ears` file, or to the pasted text. If several `.ears` files match, list them and ask which.
For a directory, `find <dir> -name '*.ears'`.

When validating a file that is part of an open change, also read `git diff main -- <file>` — a
requirement added in the current branch deserves closer reading than one that has been merged
and reviewed for months, and the report should lead with the new ones.

### 2. Parse into requirement blocks

Split on blank lines. Each block should be a bracketed ID line (`[INSIDER-7]`) followed by the
requirement text. Record `{id, lines, raw text}` and carry the starting line number through to the
report so every finding is clickable as `file:line`.

A block that does not start with a bracketed ID line, or an ID line with no requirement after it,
is finding **S1** — record it and keep parsing rather than stopping. Report IDs unbracketed
(`INSIDER-7`); the brackets belong to the file, not to prose about it.

### 3. Classify each requirement

Assign each block exactly one of: `ubiquitous`, `event-driven`, `unwanted-behaviour`,
`state-driven`, `optional-feature`, `complex`. The classification is what makes the keyword
checks possible, so do it explicitly before checking anything.

A block you cannot classify is itself the finding — it means the requirement does not match any
EARS pattern. Say which pattern it is closest to and what is missing.

### 4. Run the checks

Work through the catalog below. For each finding record `{check id, requirement id, line,
severity, what is wrong, corrected text}`.

#### Structure (severity: error)

| ID  | Check                                                                                      |
| --- | ------------------------------------------------------------------------------------------ |
| S1  | Every block is a bracketed ID line (`^\[<AREA>-<N>\]$`) followed by requirement text       |
| S2  | IDs are unique                                                                             |
| S3  | Exactly one `THE <system> SHALL` spine per requirement                                     |
| S4  | No condition clause after the response — a trailing `WHEN`/`WHILE`/`WHERE`/`IF` is invalid |
| S5  | Structural keywords are ALL CAPITALS (`WHEN`, `WHILE`, `WHERE`, `IF`, `THEN`, `THE`)       |
| S6  | RFC 2119 keywords are ALL CAPITALS (`SHALL`, `SHALL NOT`, `MUST`, `SHOULD`, `MAY`, `IFF`)  |

#### Pattern conformance (severity: error)

| ID  | Check                                                                                  |
| --- | -------------------------------------------------------------------------------------- |
| P1  | Every requirement classifies as exactly one of the five patterns, or as complex        |
| P2  | `WHERE` introduces an optional feature or configuration, never a general condition     |
| P3  | `IF` introduces an undesired condition, never a normal trigger; `THEN` present with it |
| P4  | `WHILE` introduces a persisting state; `WHEN` introduces a discrete trigger            |
| P5  | Complex requirements order clauses `WHERE` → `WHILE` → `WHEN`/`IF`                     |

**P2 and S4 are the two failures that occur most often in practice.** `WHERE` reads like
"in the case that" in ordinary English but means "in configurations including this feature," so
authors reach for it to express a condition. And when an author wants to note that a requirement
holds despite some state, they naturally append `even WHILE <state>` after the response — which
puts a condition after the behavior and, worse, uses a capitalized keyword in a position where it
has no defined meaning. Check both on every requirement.

For S4, the fix is usually one of two shapes. Either lift the clause into the prefix:

```text
WHILE <state> WHEN <trigger> THE <system> SHALL <response>
```

…or, when the point is that the requirement holds _independently_ of that state, keep it in the
response as lowercase prose so it carries no keyword meaning:

```text
WHEN <trigger> THE <system> SHALL <response> regardless of whether <state>
```

Prefer the second when the requirement is meant to be unconditional with respect to the state.
The first form scopes the guarantee to that state only and leaves the other case unstated.

#### Testability (severity: warning)

| ID  | Check                                               |
| --- | --------------------------------------------------- |
| T1  | The requirement asserts something a test could fail |

T1 is the only quality check in this skill, and it is here because it has a concrete downstream
consumer rather than because unfalsifiable requirements read badly: `implement-ears-requirements`
cannot converge on a requirement no test can fail, and will report it `unverifiable` on every run
forever. Flag the unmeasurable quantity and name a countable one — "the work grows with history"
becomes "the number of lookups grows with history".

Nothing else about how a requirement is _written_ is in scope. Do not report voice, subject naming,
word choice, redundancy, dangling referents, or vocabulary consistency, and do not propose rewrites
for them. Those are judgment calls with no single right answer; raising them as findings invites a
round of rewrites that churns the file without making it more correct. If prose quality matters to
the author, that is a review they ask for, not a validation result.

#### Cross-requirement (severity: error)

| ID  | Check                                                                                                 |
| --- | ----------------------------------------------------------------------------------------------------- |
| X1  | No two requirements contradict each other                                                             |
| X2  | A requirement stating an exception to another does not contradict it — the general one must be scoped |

X1 and X2 are the reason this skill reads the whole file rather than each requirement in
isolation. A new requirement that carves out an exception is only correct if the requirement it
excepts was narrowed to admit it; otherwise the file asserts both "always X" and "sometimes not
X", and a reader will act on whichever they read first. When you find this, the rewrite must
cover **both** requirements.

### 5. Report

Use the structure below, then offer to apply the rewrites.

## Report structure

````markdown
# EARS validation: <file path>

**Requirements parsed:** <n> · **Errors:** <n> · **Warnings:** <n>

| Req        | Pattern          | Verdict | Checks |
| ---------- | ---------------- | ------- | ------ |
| INSIDER-1  | ubiquitous       | valid   | —      |
| INSIDER-17 | optional-feature | error   | P2, S4 |

## Findings

<Errors first, then warnings. For each:>

### [error] INSIDER-17 — `P2` `WHERE` used for a condition, not an optional feature

`path/to/file.ears:69`

<One or two sentences on what the keyword actually means and what this requirement is really
saying. Then:>

```diff
-[INSIDER-17]
-WHERE a caller names a region identifier explicitly
-THE system SHALL compute and return coverage even WHILE the flag is disabled
+[INSIDER-17]
+WHEN a caller requests coverage for a region identifier it names explicitly
+THE system SHALL compute and return coverage for that region identifier regardless of
+whether the flag is enabled
```
````

If the file is clean, say so in one line and list the pattern distribution — it tells the author
at a glance whether the file leans on complex requirements more than it should.

## What good looks like

- Every error names the keyword's actual meaning, so the author learns the rule rather than just
  taking the patch.
- Rewrites keep the author's vocabulary. If your rewrite renames domain concepts, you have
  changed the requirement, not fixed it.
- A contradiction finding rewrites both sides.
- Nothing in the report is a matter of taste. If a finding could reasonably be answered "I prefer
  it my way," it should not have been reported.

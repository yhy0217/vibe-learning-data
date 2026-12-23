# Semantic Idea / project dedupe (reference for `/idea` and `/groom-ideas`)

Read and execute this file **before creating** a Linear Idea issue in `/idea` or an Amplified
project in `/groom-ideas` (`../../groom-ideas/references/bootstrap.md`). Mandatory on every
create path, including `--yes`.

**Do not invent matches.** Only surface candidates you actually found in Linear. When unsure
whether two briefs describe the same customer problem, ask — never silently create.

## When this runs

| Path                                   | Timing                                                 |
| -------------------------------------- | ------------------------------------------------------ |
| File Idea (`/idea` Step 6)             | Before `save_issue`                                    |
| Accept Idea (`/groom-ideas` bootstrap) | After confirm (bootstrap Step 7), before Linear create |

Exact same-name project reuse in bootstrap Step 9 is **not** a substitute. This step searches
by meaning across Ideas **and** Amplified projects.

## Search

Build a short query from the confirmed **customer problem** (and title / kebab name if known).
Prefer distinctive nouns and the affected user over solution wording.

1. **Ideas** — `list_issues` with the `Idea` label:
   - Always search the **target team** (the team about to receive the Idea, or the project's
     team).
   - Also run a **workspace query** with the problem keywords (no team filter, or adjacent
     teams if ownership was ambiguous) so cross-team duplicates are not missed.
   - Include `Triage`, `Backlog`, and `Todo` when those states exist; skip `Canceled` /
     `Duplicate` / `Done` unless the user asks to reopen something.
2. **Amplified projects** — `list_projects`:
   - Prefer filtering to projects that carry the `Amplified` label (or whose description /
     documents look Amplified when the label filter is unavailable).
   - Match on project **name** and **description** against the customer problem — not only
     exact `spec.name` equality.
   - Include active / planned / backlog projects; skip canceled / completed unless relevant.

Cap review at roughly the top ~10 candidates per list. Read titles and short descriptions; open
a full issue/project only when needed to judge the match.

## Score each candidate

Compare **customer problem**, not proposed solution or implementation.

| Strength     | When                                                                                     | Create behavior                    |
| ------------ | ---------------------------------------------------------------------------------------- | ---------------------------------- |
| **Strong**   | Same affected user + same hardship, or near-identical title/problem statement            | **Block** silent create — must ask |
| **Possible** | Overlapping surface / partial problem overlap; could be related work or a true duplicate | Ask; do not invent certainty       |
| **None**     | Shared keywords only, different problem                                                  | Do not list as a match             |

Exact project-name match (`spec.name` / display title equal ignoring case/hyphens) is always
**Strong**.

If the search returns nothing usable, say so briefly and continue — that still counts as having
run the dedupe step.

## Present matches

When there is at least one Strong or Possible match, stop and ask (ask-user-question pattern).
Lead with the strongest match.

```text
## Possible duplicates

I searched existing Ideas and Amplified projects before creating anything.

**Strong**
- {Idea|Project}: {title} — {url}
  Why: {one sentence on the shared customer problem}

**Possible**
- {Idea|Project}: {title} — {url}
  Why: {one sentence — and that you are unsure}
```

Omit an empty section. Never pad with weak keyword hits.

### Filing an Idea — options

```yaml
question: |
  Closest match: **{title}** ({url}).
  {One sentence on why it may be the same customer problem.}
header: "Dedupe"
options:
  - label: "Comment on the existing Idea (Recommended)"
    description: "Add this brief as a comment; no new Idea"
  - label: "Create a new Idea anyway"
    description: "I confirmed this is a distinct customer problem"
  - label: "Open the match — I'll decide after looking"
    description: "Pause create; show the URL again"
  - label: "Cancel"
```

If they choose **comment**: `save_comment` on the existing Idea with the brief (customer
problem, why now, hypothesis, evidence, routing). Confirm with the existing URL. **Do not**
`save_issue` a new Idea.

If **create anyway**: proceed with Step 6a create. Record in the new Idea's brief that the
user explicitly declined the match(es) listed (title + URL).

### Bootstrapping a project — options

```yaml
question: |
  Closest match: **{title}** ({url}).
  {One sentence on why it may be the same work.}
header: "Dedupe"
options:
  - label: "Reuse the existing project (Recommended)"
    description: "Stop create; point me at the existing Amplified project"
  - label: "Comment on the existing Idea instead"
    description: "Only if the match is an Idea — add a comment, no project"
  - label: "Create a new project anyway"
    description: "I confirmed this is distinct work"
  - label: "Cancel"
```

- **Reuse project** → stop bootstrap create; print the existing project URL. Do not create a
  second project or a duplicate Idea.
- **Comment on Idea** → `save_comment` as above; stop project create.
- **Create anyway** → continue bootstrap. Keep the explicit override in mind for the
  confirmation / report (mention declined match URL once).

`--yes` skips the _details_ confirmation dialog only. It does **not** skip this dedupe stop
when Strong or Possible matches exist.

## Rules

- Always run the search before `save_issue` (new Idea) or `save_project` (new project).
- Strong match → never create without an explicit user choice to create anyway (or reuse /
  comment).
- Possible match → ask; if the user is unsure, prefer comment / reuse over create.
- Zero matches → continue; say "No close Ideas or Amplified projects found." once.
- Linear MCP unavailable → hard stop (same as the rest of `/idea`); do not create locally.
- Advancing an existing Idea → still search for Amplified **projects** and other Ideas; skip
  treating the selected source Idea as a self-duplicate.

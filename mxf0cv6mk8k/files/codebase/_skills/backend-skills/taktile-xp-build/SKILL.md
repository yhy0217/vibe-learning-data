---
name: taktile-xp-build
description: Builds an approved Taktile XP doc into a stack of small PRs. Checks the approval gate, plans the PR stack (settings, storage, input, eligibility, trigger, hook, actions), runs one component skill per layer, stacks the branches with plain git, opens the PRs for Eng review, then records each PR in a Change log row and sets Status = Building in the Notion doc. Also resumes a partly built stack and plans a stack without building it ("plan only"). Run only when a human names it.
disable-model-invocation: true
metadata:
  id: 0a041083-00a1-4e81-9207-2c3a7e7eedb2
  version: 10
  product_area: NET_TERMS
---

# Build a Taktile XP from its approved doc

Phase 2 of the two-phase flow: Ops and Eng worked out the XP doc together, Eng approved it, and now
this skill turns it into a few small PRs that Eng can review quickly. It plans the stack, runs the
component skills in order, and keeps the doc and the registry in step.

Inputs: the XP doc URL (a row in the Notion data source
`collection://f30f4e8e-8f79-47da-9ddd-872c12d124a2`), and optionally "plan only" or "resume".

The feature guide is the menu every layer classifies against:
`backend/backend-net-terms/.agents/skills/taktile-xps/` (`SKILL.md` and `references/`).

## Constraints

MUST NOT build anything until the build gate in
`.agents/skills/taktile-xp/references/xp-doc-contract.md` passes (Step 2 adds the build-only checks).
"Plan only" may run without the gate, and then it writes nothing.

MUST NOT write code itself. Every code change comes from the component skill named for its layer.
If a layer needs a change no component skill covers → **STOP**.

MUST NOT build a 🔴 part past what its approved **Proposed approach** says. The approach is written
at design level, so technical details it leaves open are yours to decide: follow the nearest
existing XP, and explain the choice in the PR description for Eng. A business question it leaves
open (a threshold, who is included, what happens to retailers) is a STOP, not a choice to make on
Ops' behalf. MUST NOT build a new backend action: that is `taktile-xp-request-new-action`, then Eng.

MUST NOT merge, approve, force-push over someone else's commits, or push to `main` or `green*`.
Ops have no merge rights; every PR waits for Eng review.

MUST NOT set `Status` to anything except `Building`. `Live` belongs to `taktile-xp-go-live`;
`Approved` belongs to Eng.

MUST NOT overwrite Notion content. Append rows to the **Change log** table and notes to the
**Engineering notes** toggle; never replace or edit existing content. MUST NOT write in a 🙋
callout, a **Proposed approach**, or the "Example rows" toggle. While this skill runs, it is the only
one that writes to Notion. Step 6's routine write-back and Step 3's surprise notes need no yes;
tell Ops what was written.

MUST NOT ask Ops for Kotlin names, types or file paths, and MUST NOT show them to Ops either: no
file, class, branch or setting names in what Ops reads. Say what changes for the XP and its
retailers instead. The code-level detail goes in the PR descriptions and **Engineering notes**,
where Eng reads it. Explain each step in one sentence before taking it.

Eng approved this doc, so build it without asking Ops to re-approve the design. Ask only on a
**surprise** (Step 3). When a component skill run by this skill asks for an OK or a yes, Step 3's
surprise check takes the place of that ask.

## Step 0: Prerequisites

Tell Ops: "First I'm checking that this computer can open PRs and read the doc."

Check, and STOP with the fix if any fails: the working directory is the `backend` repo; `git status`
is clean; the Notion MCP can fetch the doc; fresh `origin/green` has the feature guide, including
`references/xp-registry.md` (if not, its PR must merge first). Then note how PRs will be opened
(GitHub connector, `gh`, or links for Ops to open), per **Branches and PRs** in
`.agents/skills/taktile-xp/references/xp-doc-contract.md`. A missing connector is not a blocker;
recommend it once. Also note whether the Taktile connector works (check 6 in
`.agents/skills/taktile-xp/references/prerequisites.md`): the input layer uses it to check the live
flows a shared field reaches, and falls back without it. Every branch, push and PR step below follows that section.

## Step 1: Read the doc

Tell Ops: "I'm reading the XP doc and checking it is approved."

Fetch the page with its discussions and read it by `.agents/skills/taktile-xp/references/xp-doc-contract.md`.
From the properties take `XP Name`, `Status`, `Overall classification`, `Eng reviewer`, `Taktile
flow slug(s)`, `Target shadow date` and `Target live date`. If a section title is missing, STOP,
even in "plan only". For each of the contract's six **parts** (Who's included to Rollout &
monitoring), record its **Reuse** cell from Summary's **Approach at a glance** table and its
**Proposed approach** text, ignoring placeholders. Read the **Engineering notes** toggle, and the
PR column of the **Change log** for PRs already opened.

Work out the nearest existing XP to copy from (whose trigger and actions this XP reuses) from the
feature guide's `references/xp-registry.md` and the code; the approach or Engineering notes may name
it. Never ask Ops for it.

## Step 2: Gate

First: if `Status` = `Live` and the change is only a ramp or flag flip, hand off to
`taktile-xp-go-live` and skip the rest of this gate. Go-live writes that Change log row itself.

Otherwise run every check and report all failures together, each in one plain sentence.

| Check                                                                                                                                                                                                                                                              | On failure                                                                                   |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------- |
| `Status` ∈ {`Approved`, `Building`, `Live`}, and `Eng reviewer` is set                                                                                                                                                                                             | STOP: "Eng hasn't approved this doc yet."                                                    |
| Every part has a filled **Reuse** cell and a filled **Proposed approach**                                                                                                                                                                                          | STOP: the doc is unfinished; offer `taktile-xp-draft-doc`                                    |
| No unresolved comment thread sits on any part's **Proposed approach**                                                                                                                                                                                              | STOP: name each thread and ask whether it is settled                                         |
| `Overall classification` equals the worst **Reuse** cell (🟢 Standard, 🟡 Standard + extensions, 🔴 Needs Eng design)                                                                                                                                              | STOP: ask Eng to reconcile                                                                   |
| `XP Name` (after any `[TEST]` prefix) gives a usable `<xp-short-name>`, and `Taktile flow slug(s)` holds at most one slug. If it is empty, write the derived slug (contract **Names**) there and tell Ops to create the Taktile flow under it before staging tests | STOP: say which failed (an unusable name: ask Ops to rename the XP; several slugs: Eng work) |
| What happens after Taktile decides has no `new` action, unless its **Proposed approach** links a **merged** PR that built it, or defers the row out of this build                                                                                                  | STOP: offer `taktile-xp-request-new-action`                                                  |
| Data in Snowflake needs no new table, column or loader in this repo, unless its **Proposed approach** links a **merged** PR that built it (work it gives DS outside this repo is fine)                                                                             | STOP: no component skill builds it; it is Eng work from the approved approach                |
| The XP is limit-increase-shaped: its actions are raise limit, move to NET60, admin comment, or no action                                                                                                                                                           | STOP: see below                                                                              |
| `Status` = `Live`: Change log has a row dated today naming the sections to change, **Reviewed by** filled                                                                                                                                                          | STOP: add the change-log row first                                                           |

When the XP is not limit-increase-shaped, say: "This XP needs a new outcome, fetch and apply
pipeline. Eng designs and builds that from the doc's approved **What happens after Taktile decides**
approach; these skills only extend the shared limit-increase pipeline." If the gap is a new action,
offer `taktile-xp-request-new-action`.

In "plan only", show the failures as warnings and continue to Step 3.

## Step 3: Plan the stack

Tell Ops: "Here's the list of PRs I'll open, in the order they build on each other. Each is reviewed alone."

Start from the standard stack below and keep only the layers the doc needs. Each layer is one PR,
stacked on the one before it.

| #   | Layer                                           | Component skill (read and follow)     | New XP                                                                                     | Change to a `Live` XP: include when today's Change log row names                                    |
| --- | ----------------------------------------------- | ------------------------------------- | ------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------- |
| 1   | Settings: slug, XP, SEND_CONTROL, USE           | `taktile-xp-settings`                 | always                                                                                     | Rollout & monitoring, except ramps and flips (go-live)                                              |
| 2   | Storage registration: workflow type, slug claim | `taktile-xp-storage`                  | always                                                                                     | Data in Snowflake, or Engineering notes (storage)                                                   |
| 3   | Input: request fetcher/producer pair            | `taktile-xp-input-schema`             | always                                                                                     | What Taktile receives                                                                               |
| 4   | Eligibility evaluator and its tests             | `taktile-xp-trigger` (evaluator only) | when Who's included's rules table has at least one filled row                              | Who's included                                                                                      |
| 5   | Trigger job, handler, queue registration        | `taktile-xp-trigger` (job + handler)  | always                                                                                     | When they're sent to Taktile, or layer 3 or 4 hands back a changed `produce` signature or evaluator |
| 6   | Hook at the entry point, trigger-site test      | `taktile-xp-trigger` (hook)           | always; when When they're sent to Taktile is 🔴, the net-new trigger is built here         | When they're sent to Taktile                                                                        |
| 7   | Actions: tags, currency branch, mapping, guards | `taktile-xp-actions`                  | always                                                                                     | What happens after Taktile decides                                                                  |
| 8   | Monitoring: log monitors in `platform-configs`  | `taktile-xp-monitoring`               | always; for an XP on the shared limit-increase pipeline this is a coverage check, not a PR | Rollout & monitoring (monitoring)                                                                   |

Layer 1 must precede layer 2, because the storage layer maps the new slug setting. Layers 3–8 follow
the order above, so each PR compiles on top of the previous one. Layer 8 opens at most a
`platform-configs` PR (monitors); for a new pipeline, it merges only after the backend code that
writes the monitored log lines is deployed. Go-live is `taktile-xp-go-live`.

There is no separate registry PR: the registry row goes in the **last** PR (Step 4), so a fully merged
stack is always in the registry. A catalog correction goes in the PR whose change made it necessary.

**Shared build context.** Fix these once, by the "Names derived from the doc" table in the shared
contract, and pass the same values to every component skill so names never drift between PRs:
`<xp-short-name>`, `<XP>`, `<Flow>`, `<flow>`, `<yymmdd>`, `<handle>`, the branch per layer, the
slug, the doc URL, the nearest existing XP, and each part's **Reuse** cell and **Proposed approach**
text. Say which short form of `XP Name` you chose. On a resume, read `<yymmdd>` back from the
settings layer (grep `TAKTILE_<XP>_XP_` on that branch); never re-derive it from today.

**Estimate sizes from the nearest existing XP's files**, not from guesses. As of v1: settings about
85 lines, fetcher-plus-producer 96 (NBM) or 88 (B&M) plus wiring, evaluator 258 (NBM) or about 209
with helpers (B&M), trigger handler 112 (NBM) or 169 (B&M). The target is ~150 production lines per
layer. Show a layer estimated over that with its split at a file boundary now (for example 4a
shared checks, 4b the evaluator). A single new class cannot be split: mark it, and flag it in its
PR description.

**Show the plan** to Ops as one table: #, what the PR does in plain words (for example "Adds the
settings that switch this XP on, off in production"), and its state (`not started` / `branch only` /
`PR open` / `merged`). Under it, list the 🔴 parts the stack implements, the layers dropped and why,
and any Data in Snowflake work the approach gives to DS (outside this stack), with whether it must
exist before shadow mode starts. End with two lines:

- **Live XPs:** whether anything already live changes. Usually: "Nothing that's live today
  changes; this only adds new pieces for this XP." Otherwise, name the surprise below.
- **Review:** "Nothing merges until <Eng reviewer> approves each PR."

Keep the layer, component skill, branch and size estimate for yourself and the PR descriptions.

**Surprise check.** Check the plan for the surprises below. If there are none, say "Starting the
build now" and go on to Step 4 without waiting. Step 4 runs the same check on each layer's result
(for example the input layer's live-flow check). In "plan only", list every surprise with who would
decide it, ask nothing, write nothing, and stop here for good.

| Surprise                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | Who decides                                                                                                   |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| **Live impact:** a layer would change how something already live behaves, and there's no obvious way to avoid it: an existing setting's value, shared pipeline code other XPs run, or a field other live flows receive (from the doc's **What Taktile receives** and **Open questions & risks**, and in Step 4 from the input layer's live-flow check). Adding new settings, classes or registrations next to existing ones, or a refactor that leaves behaviour unchanged, is **not** a surprise | **Ops**, when it changes what retailers or other flows get. **Eng**, when it is only how shared code is built |
| **Business gap:** the build needs a business answer the approved doc doesn't give (a threshold, who is included, what happens to retailers)                                                                                                                                                                                                                                                                                                                                                       | **Ops**, in the doc                                                                                           |

Technical details the approach leaves open are not surprises: how a layer is sized or split,
names, which file holds what, and how to implement what the approach describes. Decide them, follow
the nearest existing XP, and explain them in the PR description for Eng.

**Handling a surprise.** People answer in the doc or in this chat, so look there; never expect a
special format.

1. **Look for an answer first.** Re-read the doc: the approach, the Change log, Engineering notes
   and their replies, and comment threads. If it already answers this exact change, the surprise is
   settled. That can be an approach or Change log row that covers it, a reply under an earlier build
   question, or a go-ahead this skill recorded earlier. Carry on, and say in that layer's PR
   description where the answer is.
2. **Otherwise ask the person running the build, once, in plain words.**
   - **Ops, live impact:** say what changes for which XP or flow, and ask whether to go ahead. On a
     yes, append to **Engineering notes** "Build go-ahead, <date>: <what changes> — <who> said yes
     during the build", and carry on. On a no, stop (step 3) and offer to change the doc with
     `taktile-xp-draft-doc`.
   - **Eng:** append to **Engineering notes** "Build question for <Eng reviewer>, <date>:
     <question>", tell Ops "This needs <Eng reviewer> to answer one technical point in the doc
     first", and stop.
   - **Business gap:** say what the doc doesn't answer. The answer belongs in the approved doc,
     where Eng sees it, so a chat answer is not enough: stop, and offer `taktile-xp-draft-doc` (its
     change mode once the doc is `Approved` or later).
   - **An earlier question still unanswered in the doc:** ask once, "The last build stopped because
     <the change>. Has that been settled?" If they point to an answer, carry on as in step 1. If they
     give an Ops go-ahead for a live impact now, record it as above and carry on. Otherwise stop.
3. **Stopping.** Discard every uncommitted change in the current layer, including files it created,
   until `git status` is clean as Step 0 requires, and delete that layer's branch if it has no
   commits of its own. Layers already committed stay as they are, and a resume picks them up. The
   stopped layer stays `not started`, so a later run rebuilds it from the doc.

These **Engineering notes** lines are appended when they happen, without a yes. Plan only never
writes them.

## Step 4: Build each layer

For each layer in order:

1. Tell Ops in one sentence what this layer does.
2. Create the branch per **Branches and PRs**: layer 1 from fresh `origin/green`, every later layer
   from the layer before it.
3. Read `.agents/skills/<component>/SKILL.md` and follow it, with the doc URL, the layer, the shared build context, and
   the hand-backs it needs from the layers below (see **Hand-backs** under this list). The
   component skill owns its closed change list, its STOP rules and its targeted Bazel tests. It
   does not write to Notion when this skill calls it: it reports what to record, and Step 6 writes it.
4. If it STOPs, stop the build too, as step 3 of **Handling a surprise** says. Report which layer,
   why, and what unblocks it. If its result shows a surprise, handle it as Step 3 says before going
   on.
5. If the first line of its result is exactly `no change needed`, the layer has no PR: drop it,
   delete its empty branch, and say so. Every line after that first one is still its hand-back:
   keep it verbatim for later layers and for Step 6. Notes it meant for its own PR description go
   in the next PR's description.
6. Check the size. Count changed production lines, excluding `src/test`, `src/componentTest`,
   `src/integrationTest` and `src/testFixtures`. Over ~150 and more than one class changed: split it
   at a file boundary yourself, for example the hook separately from the handler, and tell Ops one
   more PR was added. Over ~150 in a single new class: continue, and say so in that PR's
   description. Never split a class.
7. Run `/simplify` on the layer's diff, then re-run the component skill's tests if it changed anything.
8. Commit with a one-line message `Taktile <xp-short-name>: <layer>` and the trailer
   `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

Continue to the next layer without asking unless a step above stopped.

**Hand-backs.** Layers 4 and 5 need layer 3's fetcher shape and `produce` signature. Layer 5 needs
layer 4's evaluator: a new one, the reused NBM evaluator, the reused B&M evaluator with its
`BmPopulation`, or "no evaluator" (also what to pass when an empty rules table dropped layer 4 from
the plan). Pass each in full, whether or not its layer opened a PR. A layer not run now (outside a
`Live` XP's plan, or built before a resume) is read from its branch or the code, as its skill does
standalone. If a layer a later one needs returns `no change needed` with nothing after it, STOP:
say which layer and what is missing, and do not let the later layer guess.

**Registry row, last PR only.** Before committing the last layer that has a PR, edit
`backend/backend-net-terms/.agents/skills/taktile-xps/references/xp-registry.md`, matching that
file's existing columns exactly. A new XP gets one appended row: slug, workflow type, settings,
trigger, actions, status `Building`, and the doc link. An XP that already has a row gets only the
cells this stack changes; leave its status. Step 0 checked that the file exists, so never create it
and never leave the row only in a PR description: go-live will not launch an XP without its row.

## Step 5: Open the PRs

Tell Ops: "Everything builds. I'll now push the branches and open the PRs; nothing merges until Eng approves."

Push and open the PRs without asking: opening them for Eng review is what the approved build is
for, and none can merge without Eng. For a dry-run row (any `[TEST]` title prefix), never push or
open PRs: keep the stack as plain local git branches, write each PR's
title and description to a local markdown file instead, and leave Step 6's PR cells empty.

- Push each branch and open its PR per **Branches and PRs**: the bottom PR's base is `main`, never
  `green`; each later PR's base is the branch below it; add the `claude` label as that section says.
- Title: `Taktile <xp-short-name> (<n>/<N>): <layer>`.
- Description: one short `### Why` paragraph linking the XP doc, naming the layer's position in
  the stack and the 🔴 part whose approach it implements, if any. Add the component skill's hand-off
  notes, such as a field contract or a settings table, under it.
- Request the Eng reviewer's review on every PR. Find their GitHub handle as **Branches and PRs**
  says, and ask Ops for it only if that finds nothing.
- Open a PR as draft only when its component skill says it is blocked on someone, and name who.

## Step 6: Write back to the doc

After the PRs exist, write these without asking, then tell Ops in a sentence what was added:

- **Change log** table: append one row per PR, in stack order, with today's date, what it builds in
  plain words (for example "Settings for the XP, off in production (1/7)"), the sections it
  implements, the PR link, and **Reviewed by** left for Eng.
- **Engineering notes** toggle: append what the component skills reported to record (for example
  the exact setting names, or the monitoring coverage), after what is already there.
- **`Status`**: set to `Building` if it was `Approved`. Leave `Building` and `Live` unchanged.

Finish with the plan table updated to `PR open`, the PR links, and the next step: Eng reviews and
merges bottom-up, then `taktile-xp-go-live` runs the staging tests and the go-live.

## Resume a partly built stack

Use this when the user says "resume", or when Step 3 finds existing work. First rebuild the state:

1. PRs in the **Change log**'s PR column: read each one's state, base, head and review status per
   **Branches and PRs**.
2. Branches matching `<handle>/taktile-<xp-short-name>-*`: list them with
   `git for-each-ref refs/heads/<handle>/taktile-<xp-short-name>-*`, and spot ones with no PR.
3. The shared build context: take `<XP>` and `<yymmdd>` from the existing settings layer.

Then, per layer:

| State found                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | Action                                                                                 |
| ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------- |
| merged                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | skip; rebase later layers onto fresh `main` and retarget their PRs                     |
| PR open, no unaddressed review comments                                                                                                                                                                                                                                                                                                                                                                                                                                                                     | keep; stack later layers on it                                                         |
| PR open with review comments                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | do not rebuild; offer `default-eng:address-github-comments` for that PR, then continue |
| branch exists, no PR                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | check that it compiles and is within its change list, then include it in Step 5        |
| not started                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | build it in Step 4                                                                     |
| that layer's design changed after it was built: a later Change log row (other than this skill's own rows for its PRs) whose **Sections** include a section that layer implements, or an edit to one of those sections. A layer implements the sections Step 3's stack table names for it. Engineering notes and comment threads count only through a Change log row that names them, so build questions, go-ahead notes and replies to them never do, and neither does a change to another layer's sections | STOP: ask whether to amend that layer's PR first                                       |

Show the plan table with these states, then run Step 3's surprise check. It first looks in the doc
for answers to anything an earlier run asked. On resume, Step 6
appends Change log rows for the new PRs only.

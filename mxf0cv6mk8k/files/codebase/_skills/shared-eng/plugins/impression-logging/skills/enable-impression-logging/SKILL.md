---
name: enable-impression-logging
description: >
  Add impression logging to a product or brand surface across repos. Use when
  shipping a new surface, adding tile containers, or making a surface appear
  in canonical impressions.
metadata:
  product_area: DEVELOPER_PRODUCTIVITY
  id: 06a08fbd-d898-4c5e-98b1-d1a156e094be
  version: 47
---

# Enable impression logging

Read `references/contracts.md` first. Sequence, skill names, and failure
classes live there. Do not restate them.

- `references/event-fields.md` — where surface, container, variant, and
  join ids live on typed vs legacy client events. Pair families by data
  fetch id (request id). Do not restate slots here.
- `references/naming.md` — surface, container, and variant names
- `references/linear.md` — confirm before every Linear write
- `references/canonical.md` — registry and CDM mappings
- `references/sign-off.md` — author-time checks before a backend PR and
  before reporting a launch done

State machine: resume from repositories and the Linear project; do not skip
a gate; do not report done until sign-off passes; delegate to the contracts
table, never reimplement. If a named skill is not loadable, stop and name
it. Do not invent a substitute.

When a file under `references/` cites a Notion page, GitHub path, or other
doc, use the text in `references/`. Do not open or fetch that original to
re-read the same rule.

To find this launch's design doc, Linear project, PRs, or code, search
only Notion, Linear, Google Drive, this workspace, and repositories that
are already in the workspace. Do not search the public web. If those
sources have no result, it does not exist; do not widen the search.

Do not narrate process (files you will read, how you reconstruct state).
Do not lecture a contract to justify a question. Keep it short. Ask, then
stop.

## Progress

On a fresh start, create the progress list immediately after the opening
reply. On Resume, create it after reconstructing durable state, so completed
steps reflect evidence rather than the user's summary. Use `TodoWrite`,
`update_todos`, or the host equivalent when available. Nine entries, display
only, not source of truth. Passed = completed; later = pending; exactly one
actionable step in progress (even when 2, 3, and 4 can run in parallel).
That todo list is where the developer watches progress. Do not also paste it
into the chat. If no progress tool is available, skip the list and continue.
Update it when a gate passes, before another step, and once per intake round.

1. `0 Intake`
2. `1 Protos`
3. `2 Data foundations`
4. `3 Backend`
5. `4 Client boilerplate`
6. `5 Client implementation`
7. `6 Validation`
8. `7 Canonical activation`
9. `8 Steady-state proof`

Intake: rename once per question round to
`0 Intake — round N of 3: <short label>`.

When stopped waiting, leave that step in progress. Do not mark it
completed. Put the wait in the title: intake uses the round rename;
steps 1 to 8 keep the step name and append a short blocker, for example
`5 Client implementation: waiting on ICs`.

## Fresh-start opening

Use this opening only when there is no Linear project or existing PR to
resume. Before the progress list, any search, or any linked doc, write four
things in this order:

1. Greeting, then what this is and what it will do. This skill adds
   product or brand tile impression logging on the Faire retailer apps so
   those impressions land in the canonical datasets. It will run that
   work from intake through canonical cutover.
2. What the work covers: one unlabeled sentence from the Progress
   titles. Do not number them. Do not paste that list.
3. Done means: logging live on every in-scope platform, validated in
   staging, registered canonically, legacy events still emitted until the
   Data org finishes migrating.
4. This often spans more than one day. Ask them to pin the chat. If the
   chat is lost: `/enable-impression-logging`, name the surface, point at
   the Linear project. A new agent reconstructs from that project.

Orientation only: no mechanism, caveat, or proto name.

Write the four items in chat first, in that order, even if the prompt
already lists workspace repositories. Do not start by confirming those
checkouts. Then create the Progress entries with the host todo tool; that
panel is the live checklist. Then Session startup. Do not paste those nine
titles into the chat.

Resume skips this opening. Read the durable sources first, then give the
resume recap defined below. Do not repeat the orientation or pinning copy on
every resumed session.

## Workspace

On a fresh start, this runs once a starting path is chosen (Session
startup step 3). On Resume, it runs after durable evidence establishes the
platform scope. Fast check of workspace roots only (sibling, multi-root, or
selected remote). Not a tree search. A GitHub URL is not enough. Check all
six:

- needed for those steps: `backend`, `datascience`, `cdm`
- clients: `frontend` (web), `ios`, `android`

A platform list stated directly by the user is settled. A design doc only
proposes Platforms: put the proposal in Recap and let their confirmation
settle it. Guided intake asks Platforms in round 1.

On Resume, take Platforms from the enum task and corroborate them with PRs.
Do not re-ask when durable sources agree. If the enum task is missing the
field or durable sources conflict, ask once with the reconstructed proposal
first.

Do not mention a missing client until Platforms is recorded. Then a
client is in scope only if they chose it.

All six present: do not mention the check. After Platforms is recorded,
continue unless a needed root is missing (backend, datascience, cdm, or
a chosen client).

If a needed repo is missing (`backend`, `datascience`, `cdm`) before
Platforms is recorded: warn those three only. After Platforms is recorded,
needed roots are those three plus each chosen client. Name what is here
and what is missing among those roots. Do not invent a change in a
repository that is not here. Then **options**, how to proceed:

1. Proceed anyway. Implement only steps whose repos are here. For each
   missing repo they still want work on, leave a Linear ticket per
   `references/linear.md`.
2. Set up locally: clone or pull missing `Faire/<repo>` checkouts next to
   this workspace, add them, re-check.
3. Remote agent: start `/enable-impression-logging` again with those
   repos already selected. If this host can add them to the current
   workspace, do that and re-check instead.

Wait. If they set up locally, or repos were added here, re-check when
that is done. If they restart, stop and name the repos to select next
time. If they proceed, hold the missing set until the Linear project is
known, then include a `Workspace` note in the enum-task draft: present
roots, missing in-scope roots, and `proceed anyway`. Create the confirmed
missing-repository tickets after the enum task exists. On Resume, recover
the choice from that note and those tickets; if neither exists, ask again.

## Session startup

Choose the route from the invoking request before replying:

1. They named a Linear project or linked existing PRs: Resume. Skip the
   fresh-start opening; Resume runs Workspace itself.
2. Bare invocation with no launch information: after the opening, do not
   search or check the workspace. Ask how they want to start, with four
   options: share a design doc; share a Linear project; describe what they
   are creating; walk through intake. Then stop. No options tool: ask that
   one question in chat and list the same choices. A Linear project here
   switches to Resume.
3. Once they have chosen or supplied a design doc, description, or guided
   intake, run the Workspace root check. If it asked how to proceed, stop
   and wait for that answer.
4. Design doc: search the allowed sources, then Recap or ask the first
   missing intake round.
5. Description: do not ask whether they have a design doc. Recap from their
   description.
6. Guided intake: do not ask whether they have a design doc. Open round 1.

Design-doc and description paths settle Platforms from their statement or
Recap confirmation, then finish the missing-client check. If that asks
Platforms or how to proceed, stop and wait.

## Resume

State lives in open and merged PRs, proto enums, the registry entry, the
enum task (including its `Workspace` note), and confirmed
missing-repository tickets. Nothing else.

On this path, before the first substantive chat reply, asking, or editing:

1. Identify the surface from their words or existing PRs.
2. Read the Linear project and every linked ticket and PR.
3. Reconstruct Platforms and the prior Workspace decision. Trust the enum
   task when other durable sources agree. Ask only when the field is absent
   or sources conflict.
4. Run the Workspace root check against the reconstructed in-scope
   platforms. Apply the recorded proceed choice when it exists.
5. Evaluate every gate from observable facts, not memory. Later work does
   not waive an earlier missing gate; keep later gates satisfied so they
   are not repeated.
6. Create the reconstructed Progress list.
7. Give one short resume recap: surface, platforms, completed gates, and the
   first incomplete gate. Do not ask for generic confirmation.
8. Ask only the first blocker durable evidence cannot answer. Containers
   and variants come from the enum task; ask only when they are absent or
   conflict with another durable source.

Skip every satisfied gate. Walk remaining gates without pausing for
permission. Ask only at a blocker you cannot close.

## Intake (step 0)

### Design doc

Only when they chose a design doc or linked one. Skip this search when
Resume found a project, and skip it when they described the launch or
chose walk through intake. A first message that names a surface is a
description, not a hunt.

Look before asking intake. Use what they linked. Then search the company
sources above for this surface. If found, read it and recap. If none: ask
once whether they have one. None is complete; do not block; do not ask
again.

### Recap

After a description they gave, or after the design-doc search when that
path applies: if they gave a doc, surface, containers, or platforms, infer
all fields the evidence supports. Resume uses its own evidence recap and
does not return to intake confirmation.

One short opener, then markdown bullets, one filled field per line, bold
label then value. Do not bury claims in a paragraph. Do not number. Omit
unfilled fields entirely (no "unknown", no missing-repo notes). Then one
ask: is that understanding correct? Progress: `0 Intake — confirming
understanding`.

The picker UI is what they see. Put the opener and every filled bullet
inside `AskQuestion` `questions[].prompt` (some hosts name that field
`question`). Then "Is that understanding correct?" Options: yes; I'll
correct it in chat. Repeat the same recap in chat in that same turn.
A prompt of only "Is that understanding correct?" is a failure: they get
a yes/no with no claims. Do not call the picker until the prompt contains
at least one `**Label:**` line from Allowed labels. After the recap is
ready, no further tools in that turn. No picker: chat recap only, then
the same one ask.

```markdown
You’re adding product tiles on a new Seasonal Picks destination.

- **Tile type:** product
- **Platforms:** Android, iOS, and web
- **Rendering:** SDUI
- **Surface:** Seasonal Picks
- **Containers:** hero carousel; results grid
```

Allowed labels: **Tile type** (product, brand, or both); **Platforms**;
**Rendering** (SDUI or native); **Surface** (name);
**Containers** (what each shows); **Endpoint**; **Variant need**;
**Analytics partner**; **Linear project**.

After they confirm or correct: record agreed fields; ask only what is
still missing. Skip any round they already fully answered. If every field
is filled, confirmation completes intake; do not run the rounds.

### Asking

Question-and-answer from first ask to last. Every question has answers
attached (host `AskQuestion` in Cursor). Three rounds in that form, never
a prose wall. No such tool: one question per reply. Ask a round, then
stop. No tools and no `references/` re-read while a round is open.
Repository search once, before round 1.

Put each question in `AskQuestion` (`questions[].prompt`); that is what
they see. Lead with any inferred answer. Do not add filler options.

Skip anything already answered. Empty round: go to the next.

**Round 1 — what and where.** Independent.

1. **Options.** Product tiles, brand tiles, or both?
2. **Options**, multi. Which platforms? Android, iOS, web. Skip if
   they already stated them.
3. **Options.** SDUI (server-driven) or native? Offer both; SDUI is the
   `references/` word.
4. **Inline.** What are they adding, and the surface name if they have one?

**Round 2 — containers.** Needs the surface name from 4.

5. **Inline.** Which containers? Description, or a name if they have one.
   One naming-rule line after the question. Product and brand companions
   are two names, not one.

**Round 3 — the rest.** 7 needs the container list; 6, 8, 9 ride along.

6. **Inline.** Which endpoint? List real candidates already found; do not
   invent options.
7. **Options**, once per container. Same look, different content that must
   be reported separately (holiday/seasonal shop swapping by occasion).
   Not a filter or sort: those usually reorder the same set. Options:
   none, by occasion, by tab, by filter state, or describe another. Most
   need none; none means `EMPTY`. If they name a distinction, propose the
   variant from naming rules and confirm it.
8. **Inline.** Analytics partner: a person's name, not a team. S&A vs
   Data is for lookup, not the answer. Unknown: record it on the enum
   task and skip the tag; do not block later steps.
9. **Inline.** Linear **project**, not a ticket. Keep a named project.
   None yet: unknown until the first ticket must exist.

### After the rounds

`references/naming.md` at questions 4 and 5: quote the one applicable line
after the question. A description is enough; you propose the enum name.
Record each answer in one short line. Do not explain later-step
consequences.

Normalise names; put genuine collisions back as questions. Intake
confirmation does not reset completed-step evidence to step 1.

Create the enum task per `references/linear.md`. Do not re-ask the
analytics partner per platform.

## Steps 1 to 8

Follow `references/contracts.md`. Looks-done is not a passed gate. One
repository per change; the contracts table names it. Missing tree: the
enum task's Workspace note and a Linear ticket in lieu of that work.

Steps 2, 7, 8: `references/canonical.md`. Step 3 after recording:
`references/sign-off.md`. Step 6: load `validate-impression-logging`.

## Escalation

Stop and name who, and why: SDUI layout returns a null container
definition; proto refresh does not resolve the new value; Android or iOS
refuse because the parent surface is unknown; a named skill is missing.

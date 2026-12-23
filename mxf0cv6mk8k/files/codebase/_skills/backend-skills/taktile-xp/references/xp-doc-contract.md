# The XP doc contract (shared by every taktile-xp skill)

Every `taktile-xp-*` skill reads XP docs by these rules. They live here once; skills link to this file
instead of restating them. `taktile-xp-draft-doc/references/notion-contract.md` adds the rules for
**writing** the body.

The doc is written for people: Ops and Eng fill it in and work out the approach together, by editing
and commenting. Claude is one way to fill it in, never its audience. Nothing in the doc is addressed to
Claude, and nothing Claude writes should read as if it were.

## Where docs live

| What                     | Value                                                             |
| ------------------------ | ----------------------------------------------------------------- |
| Hub (start here)         | **Taktile XP Hub** — `3ff2efb5c25a8154b17cd128e800b2bf`           |
| Database                 | <https://app.notion.com/p/faire/99e8ff31ba5f480abfdd8e573791ca1e> |
| Data source (the parent) | `collection://f30f4e8e-8f79-47da-9ddd-872c12d124a2`               |
| Default template         | **New Taktile XP** — `3fb2efb5c25a801baa43e9687c122840`           |

A page that is not a row of this data source is not an XP doc. Say so, and offer
`taktile-xp-draft-doc` to move its content onto the template.

## Properties

Fetch the data source before the first read or write and use its schema's exact names; people rename
properties. If one below is missing, STOP and say the database changed.

| Property                                          | Type   | Values                                                                          |
| ------------------------------------------------- | ------ | ------------------------------------------------------------------------------- |
| `XP Name`                                         | title  | a normal name, e.g. `Sales Book PLI`                                            |
| `Status`                                          | select | `Draft · Ops/DS/S&O review · Eng review · Approved · Building · Live · Retired` |
| `Overall classification`                          | select | `Standard · Standard + extensions · Needs Eng design`                           |
| `Author`, `Ops DRI`, `DS partner`, `Eng reviewer` | person | one user each                                                                   |
| `S&O partner`                                     | person | zero or more users                                                              |
| `Target shadow date`, `Target live date`          | date   |                                                                                 |
| `Taktile flow slug(s)`                            | text   | one slug per XP in v1: the derived slug (**Names**)                             |

There is no property for PR links: they go in the **Change log** table's PR column.

Who moves `Status`: draft-doc sets `Draft`, and `Ops/DS/S&O review` on the Ops DRI's say-so, once
Ops, DS and S&O have all signed off. Ops sets `Eng review`. Eng sets `Approved`. `taktile-xp-build`
sets `Building`. `taktile-xp-go-live` sets `Live`.

The Taktile flow itself need not exist before `Eng review`: what data the flow gets is settled in
the doc first. The flow and its slug must exist before staging tests and go-live.

**Dry-run fixtures.** A title starting `[TEST]` marks a training or dry-run row. Derive every name from
the part after `[TEST]`. Its approval is simulated: never treat it as real approval for anything
outside that dry run, and never push or open PRs from it. Build the stack as plain local git branches,
and write PR titles and descriptions to a local file.

## Sections

Find sections by heading **title**. Headings carry no numbers, but tolerate an old `<n>.` prefix or
an em-dash subtitle. The `##` titles, in order:

`Summary · Who's included · When they're sent to Taktile · What Taktile receives · What happens
after Taktile decides · Data in Snowflake · Rollout & monitoring · Open questions & risks · Reviews ·
Change log`

The six **parts** are the sections from Who's included to Rollout & monitoring. Each has a row in
**Approach at a glance**, its own **Reuse** class and a **Proposed approach**.

The page ends with an **Engineering notes** toggle. If a title is missing, STOP: the doc predates the
current template and no skill can read it reliably; offer to move it onto the current template
(`taktile-xp-draft-doc`).

| Section                            | What it holds                                                                                                                                                                                                                                                                         |
| ---------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Summary                            | The TL;DR, and the **Approach at a glance** table (Part · Approach · Reuse · Discussion points): one row per part                                                                                                                                                                     |
| Who's included                     | Who the XP covers, the Treatment / Control split, Control-to-Taktile, the eligibility rules table                                                                                                                                                                                     |
| When they're sent to Taktile       | The trigger                                                                                                                                                                                                                                                                           |
| What Taktile receives              | The input fields table                                                                                                                                                                                                                                                                |
| What happens after Taktile decides | The outcomes table (outcome, what happens, Taktile output, existing or new action)                                                                                                                                                                                                    |
| Data in Snowflake                  | The Taktile outputs DS needs to judge the XP, named as in the Taktile flow; a table (Taktile output · Node · Where it lands · Existing or new · Lift); the approach says where each lands, who builds anything new, and whether it must exist before shadow mode                      |
| Rollout & monitoring               | Owned by Eng; Ops' sign-off doesn't cover it. An optional 🙋 box, **Anything we should know before switching this on?**; the approach holds the ramp, the staging cases and what each should show, settings and launch values, monitoring and who it alerts, and how to switch it off |
| Open questions & risks             | Unknowns, with who can answer them                                                                                                                                                                                                                                                    |
| Reviews                            | Two checklists, each inside its own toggle heading (`Ops, DS, & S&O review — before Eng review`, `Eng review`)                                                                                                                                                                        |
| Change log                         | Date · Change · Sections · PR · Reviewed by                                                                                                                                                                                                                                           |
| Engineering notes (toggle)         | Code-level detail for reviewers: code touched, exact setting names, storage, test coverage. Sections describe settings in plain words; exact names live here                                                                                                                          |

Engineering notes also hold the non-design notes recorded after approval (see **After approval**
below).

## Blocks inside a section

| Block                                                                          | What it is                                                                                                                                                   |
| ------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 🙋 callout                                                                     | **What we want**: the requirement, in business terms. Rollout & monitoring's is optional and holds only what Ops wants Eng to know                           |
| `#### 🧩 Proposed approach` heading, and the paragraphs up to the next heading | How we'll build that part. Anyone may draft or edit it until approval; after that it changes only as **After approval** says                                 |
| Tables                                                                         | Each section's details. Columns such as **Existing or new check / data / action**, **Taktile input key** and **Taktile input type** are part of the approach |
| Any other callout (📢, ⚠️, …)                                                  | Template guidance, whatever its emoji or colour; never edited                                                                                                |

**What Taktile receives** has six columns: Field · Why the flow needs it · Sensitive? · Existing or
new data · Taktile input key · Taktile input type. **Sensitive?** is `Yes` for highly sensitive data
(the Restricted tier of the Faire Data Classification Framework, plus tax or registration numbers
such as EIN) and `No` for everything else, as defined in the feature guide's `input-fields.md`.
The table lists the fields this XP's flow uses. A flow that reuses an existing request is sent every
key of that request (the feature guide's `input-fields.md`), whether or not it has a row here.

**Placeholders.** Text in italics that starts with `e.g.`, a `…` on its own, and the italic prompt
under each **Proposed approach** heading are the template's examples and prompts, not content. A table
whose only rows are an italic `e.g.` row and a `…` row is unfilled. Ignore the **Example rows** toggle
under **What happens after Taktile decides** entirely.

**Classification.** Each part's class is the **Reuse** cell (🟢 / 🟡 / 🔴) of its row in **Approach
at a glance**. An empty or placeholder cell is unfilled. The doc-wide class is the
`Overall classification` property, and it equals the worst row.

## Approval

There is no per-section sign-off. Eng reviews the whole doc, comments where they want to iterate, edits
the approach with Ops, and sets `Status` to `Approved` when everyone agrees. The approved doc, as it
reads at that moment, is the design. For a 🔴 part, the build implements its **Proposed approach**
text exactly; anything that text leaves open is a STOP, not a choice to make on Eng's behalf.

## After approval

Once `Status` is `Approved` or later, the **Proposed approach** text (with the table columns that are
part of it) is the agreed design. Only `taktile-xp-draft-doc` change mode edits it, and only after
it has added a **Change log** row for the change; Eng then re-reviews the change and fills that row's
**Reviewed by**. Revise mode never runs on a doc at `Approved` or later.

Every other write after approval records what was done rather than changing the design, and goes in
the **Engineering notes** toggle or a **Change log** row only: a staging test script, the overrides
used, monitoring coverage, a link to a new-action request. A skill that finds the design itself must
change STOPs and offers to record the change in the doc (change mode) first.

Skills read the agreed rollout (ramp, staging cases, overrides) from Rollout & monitoring's
**Proposed approach** and **Engineering notes**, and add what its optional 🙋 box asks for: dates to
avoid, retailers or situations to try in staging, and anyone else who should hear about problems.

## Who writes to Notion during a build

When `taktile-xp-build` runs a component skill, only build writes to Notion. The component returns
what it would record, and build writes the Change log rows and any Engineering notes. A component
skill writes to Notion only when run standalone. A component with nothing to commit reports exactly
`no change needed`, and build drops that layer's branch.

## The build gate

Every skill that changes code or settings (build, settings, storage, input-schema, trigger, actions,
go-live) checks this before acting, and STOPs with a one-sentence reason on any failure:

1. `Status` is `Approved`, `Building` or `Live` (go-live: `Building` or `Live`), and `Eng reviewer` is
   set.
2. Every part in the skill's scope has a filled **Reuse** cell and a filled **Proposed approach**.
3. No unresolved comment thread sits on the **Proposed approach** of a part in the skill's scope.
   Fetch comments for all blocks, unresolved only. A thread there means the design is still being
   discussed: name it and ask whether it is settled.
4. For a `Live` XP, the **Change log** has a row dated today that names the section being changed and
   has **Reviewed by** filled. Ramps and flag flips are go-live's and need only the row.

When `taktile-xp-build` has already run the gate and calls a component skill, the component skill does
not re-run it.

## Names derived from the doc

Ops never supplies these. Derive them from `XP Name`, show them in plain words, and use the same values
in every layer. `taktile-xp-build` fixes them once and passes them on; a skill run standalone derives
them the same way. If the name is long, shorten it to its recognisable core (`Sales Book proactive
limit increase` → `sales-book-pli`) and say which short form you chose.

| Name              | Rule                                                                                                                                                                                                                 | `Sales Book PLI`                           |
| ----------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------ |
| `<xp-short-name>` | `XP Name` lowercased, words joined by hyphens, punctuation dropped                                                                                                                                                   | `sales-book-pli`                           |
| slug              | `<xp-short-name>-xp`. Draft-doc writes it to `Taktile flow slug(s)`; Ops creates the Taktile flow under exactly this slug                                                                                            | `sales-book-pli-xp`                        |
| `<XP>`            | `<xp-short-name>` upper-cased, hyphens → underscores                                                                                                                                                                 | `SALES_BOOK_PLI`                           |
| `<Flow>`          | PascalCase                                                                                                                                                                                                           | `SalesBookPli`                             |
| `<flow>`          | lowercase package                                                                                                                                                                                                    | `sales_book_pli`                           |
| `<yymmdd>`        | date the settings layer was created; on a resume, read it back from that layer                                                                                                                                       | `261016`                                   |
| `<handle>`        | the prefix the person already uses on their local branches (the most common `<prefix>/` in `git for-each-ref refs/heads --format='%(refname:short)'`); with none, `git config user.email` before the `@`, lowercased | `jane.doe`                                 |
| branch            | `<handle>/taktile-<xp-short-name>-<nn>-<layer>`                                                                                                                                                                      | `jane.doe/taktile-sales-book-pli-03-input` |

Layers and their numbers: `01-settings`, `02-storage`, `03-input`, `04-eligibility`, `05-trigger`,
`06-hook`, `07-actions`, `08-monitoring`. Go-live flips use
`<handle>/taktile-<xp-short-name>-golive-<n>`. Monitors live in the `Faire/platform-configs` repo, on
branch `<handle>/taktile-<xp-short-name>-monitors` there.

## Branches and PRs

Ops usually do not have the GitHub CLI (`gh`). Every skill that creates branches, pushes or opens PRs
follows these rules and never requires it.

- **Branches are plain git.** The first branch starts from fresh green: `git fetch origin green`, then
  `git checkout -b <branch> origin/green`. Each later branch starts from the one below it:
  `git checkout -b <next> <previous>`. When a lower branch changes, rebase each branch above it onto it
  in order and re-run that layer's tests.
- **Push** with `git push -u origin <branch>`, using the login the person's checkout already has. If
  the push fails on authentication, STOP and point them to the Taktile XP Hub's setup section. Never
  ask for a token.
- **Open PRs** with the first of these that works:
  1. the GitHub connector's create-pull-request tool;
  2. `gh pr create`, if `gh auth status` passes;
  3. neither: give Ops, per PR, the link
     `https://github.com/faire/backend/compare/<base>...<branch>?expand=1` with the title and
     description to paste, and wait for them to send back the PR links before any write-back.
- **Bases:** the bottom PR's base is `main`, never `green`; each later PR's base is the branch below
  it. Once a lower PR merges, retarget the next one to `main`.
- **Reviewers:** request the doc's `Eng reviewer` on every PR. The Notion person has no GitHub
  handle, so look it up from their email: fetch the Notion user for the email, then search their
  commits with
  `gh api "search/commits?q=repo:Faire/backend+author-email:<email>&per_page=1" --jq '.items[0].author.login // empty'`.
  If `gh` is missing or not signed in, or the command fails or prints nothing, ask Ops for the
  handle once.
- **The `claude` label:** add it through the connector, or with `gh pr edit --add-label claude`. If
  neither can add labels, skip it and say so.
- **Reading PR state** (merged, open, review comments): the connector's get-pull-request tool, or
  `gh pr view`. With neither, ask Ops to paste the PR's status.
- **Recording PRs:** add each PR link to a **Change log** row (date, what was built, sections, the PR,
  **Reviewed by** left for Eng).
- **`gh stack` is optional.** If the person already uses it (`gh stack --version` works in this
  checkout), the `gh-stack` skill may do the branching and pushing instead. Never install or require it.

# faire-pay-comms-sync

Keeps the [Faire Pay Comms Hub](https://app.notion.com/p/3682efb5c25a806099faf331c36eb416)
— every retailer-facing Faire Pay email, in-product notification, and SMS —
aligned with the `backend` repo, the `frontend` repo, and Braze.

It proposes. It never edits a Comms Hub row.

A writing run adds a dated toggle to a Change Set page and sends one Slack
summary. A live run writes to the
[Change Set](https://app.notion.com/p/3e62efb5c25a803da068e7fd8b83c091) page in
the Hub and posts to `#pod-faire-pay-eng`. A send-results run writes to a
separate [review page](https://app.notion.com/p/3c72efb5c25a8041a1e9c0afd57f32a5)
and DMs whoever set the automation up. Applying a proposal is a human step.

## Why propose-only

Most of what makes the Hub useful is hand-written. `Cadence` reads "Day 3, day 7,
then weekly from day 14" and "Only sent through backfill for now". `Message`
fields document four copy variants with the condition that selects each. That
prose is better than anything this job would generate from a string diff, and an
unattended overwrite of it is unrecoverable.

So the boundary is by field, not by mode. See
[`references/field-policy.md`](./references/field-policy.md).

## Why enumeration, not a diff

The comms surface is small — a few dozen enum entries, compilers, templates, and
Braze senders — and the whole extraction runs in about half a second. A diff
over the same ground is not: a month of changes across the relevant project
trees runs to thousands of files, and grepping it down to comms symbols still
leaves unrelated hits.

More importantly, a diff answers the wrong question. Notion is a snapshot of what
is true, and it drifts on its own — this job's whole apply mechanism is a human
editing rows by hand, so hand-editing mistakes are an expected failure, not an
edge case. Only comparing against current state catches them. A diff also cannot
see omitted defaults (`active` defaults to true and is absent on most entries) or
drift that predates the first run.

The diff keeps one job: the `Cadence` tripwire.

## Flow

```text
extract-inventory.ts        code -> inventory-code.json     (script, no network)
  └─ yields the Braze senders and their property tokens

braze-reader (agent)        Braze + Google Sheets -> braze.json
  └─ the read tools listed in references/braze-reader.md, nothing else

extract-inventory.ts        code + braze.json -> inventory.json
  └─ asserts minimum counts; non-zero exit stops the run
  └─ diffs cadence files since the previous run's backend SHA

orchestrator                Notion -> notion.json

reconcile.ts                joins on the composite key -> changesets.json   (script, pure)
  └─ tags each field auto | propose

adjudicator (agent)         answers the propose fields, new rows included
verifier (agent)            re-derives every citation; drops what does not hold

form-payload.ts             changesets -> exact Notion body + Slack text    (script, pure)
orchestrator                writes the Change Set entry, sends Slack        (writing modes only)
```

Extraction runs twice because the Braze reader needs the code-side property
tokens to search on, and the inventory needs Braze's copy to be complete.

MCP tools cannot be called from a script, which is what puts the Notion, Braze,
Sheets, and Slack steps in agents and everything else in scripts. The model
never computes a diff.

## Layout

| Path                          | What it does                                                                       |
| ----------------------------- | ---------------------------------------------------------------------------------- |
| `SKILL.md`                    | The entrypoint, and the orchestrator's instructions.                               |
| `lib/config.ts`               | **Every source path, database id, and assertion threshold.** Fix moved paths here. |
| `lib/policy.ts`               | The write boundary, enforced.                                                      |
| `lib/inventory.ts`            | Assembles the inventory; owns every join.                                          |
| `lib/reconcile.ts`            | Pure set arithmetic. Unit-testable with fixtures, no credential.                   |
| `lib/payload.ts`              | Pure rendering.                                                                    |
| `lib/kotlin.ts`               | Kotlin enum-block, Guice-binding, and string-key parsing.                          |
| `lib/naming.ts`               | The key scheme and every join-strength decision.                                   |
| `references/braze-reader.md`  | Subagent brief. Isolates Braze's ~300KB schema and both namespaces' write tools.   |
| `references/adjudicator.md`   | Subagent brief. Judgment on the residue only.                                      |
| `references/verifier.md`      | Subagent brief. Clean context; citation check.                                     |
| `references/notion-schema.md` | Schema, the key scheme, and why it is shaped that way.                             |
| `references/field-policy.md`  | Which fields are derivable, which are human-owned, and why.                        |

## What lands on the Change Set page

The template's two sections — new comms, as one database per channel, and rows
that changed — plus a banner when extraction failed its own assertions.
[`references/notion-schema.md`](./references/notion-schema.md) explains that
shape and what is deliberately left out; step 10 of [`SKILL.md`](./SKILL.md) is
how it gets onto the page.

## Running it

This is an [Agent Skill](https://agentskills.io/specification), and a scheduled
run is a Cursor automation that points at it. The prompt's first non-empty line
selects the mode and must match a token exactly. `MODE=LIVE` writes the Change
Set entry and posts to the channel, `MODE=DRY_SEND_RESULTS` writes the entry
and DMs the summary instead, and anything else is a dry run that writes
nothing. Every mode reads for real. The full rules open
[`SKILL.md`](./SKILL.md).

An automation's prompt is its mode token and the skill's path:

```text
MODE=LIVE
Read skills/faire-pay-comms-sync/SKILL.md in the shared-eng repo and follow it.
```

A model may pick the skill up on its own when a conversation asks whether the
Comms Hub still matches code. That run is dry, because the conversation's first
line is not a mode token, so it reads and prints but writes nothing. In chat,
`/faire-pay-comms-sync` is likewise a dry run unless the next line is a mode
token.

During calibration, schedule the dry automation and keep live on manual trigger.

## Develop

```bash
npm install
npm run typecheck
npm test
```

The scripts run on plain Node 22.18 or later, which strips the TypeScript types
itself, so a run needs no install; `npm install` is only for the typecheck and
tests.

Run the pieces independently. Only the extractor needs the repos, and only
reconcile needs a Notion export — a `notion.json` in the shape step 5 of
`SKILL.md` describes.

```bash
npm run extract -- --backend ../../../backend --frontend ../../../frontend --out /tmp/inventory.json
npm run reconcile -- --inventory /tmp/inventory.json --notion /tmp/notion.json --out /tmp/changesets.json
npm run payload -- --changesets /tmp/changesets.json
```

The extractor exits non-zero when an assertion fails. That is the intended
behaviour: a source path moved, and a run that found nothing must not be
reportable as "no changes".

## Known limits

- **Merged is not deployed.** Both repos are read at `main`, so a comm can be
  documented before it ships. The source SHAs are stamped into every entry
  rather than hiding the skew.
- **No proposal has an owner.** No auto-write and no on-duty tag means the Hub's
  accuracy depends on somebody reading a channel post — the same follow-through
  gap that let it go stale. Revisit with a tag or auto-create for row creation if
  entries go unapplied.
- **Braze discovery is an exhaustive sweep.** Neither list is ordered by edit
  date and the `Faire Pay` tag is applied inconsistently, so there is no safe
  early exit; `references/braze-reader.md` pages both lists to exhaustion.
- **Copy can live in a third place.** Some Braze emails pull their text from a
  Google Sheet via Connected Content. That is resolvable, but Connected Content
  can also point at an arbitrary HTTP endpoint, which is not.
- **Braze's OAuth token expires in roughly twenty minutes.** A partial
  `braze.json` would read as "these rows have no counterpart in code", so the
  reader treats a failed read as fatal; confirm the connector refreshes itself
  unattended.
- **A sender's token is not derivable from its class name.** A Braze message
  joins to its backend sender through the entry-property token in its body, and
  several senders set a `BrazeEventProperties` field the naming convention
  would not predict. `brazeSenders` carries both spellings and the reader
  searches both.
- **Push notifications are out of scope.** They have no database, and the
  `Handler / fetcher` prose that mentions them must not be "tidied up".

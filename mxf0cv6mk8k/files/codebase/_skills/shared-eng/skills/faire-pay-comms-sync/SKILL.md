---
name: faire-pay-comms-sync
description: >
  Proposes updates to the Faire Pay Comms Hub in Notion from the backend and
  frontend repos, Braze, and the Google Sheets behind Connected Content. Never
  edits a Comms Hub row. Dry unless the prompt's first line is a mode token: a
  dry run only prints its proposals, and only MODE=LIVE or MODE=DRY_SEND_RESULTS
  writes them to a Change Set page and sends a Slack summary. Use for the
  scheduled Faire Pay comms sync, or on demand to check whether the Comms Hub
  still matches code and Braze.
compatibility: >
  Needs checkouts of the backend and frontend repos, git, Node 22.18 or later,
  subagents, and the Notion, Braze, Google Sheets, and Slack MCP servers.
metadata:
  product_area: FAIRE_PAY
  id: f628d693-6e41-49fc-aee6-e5d5ccc5bc29
  version: 1
---

# Faire Pay comms sync

Keeps the [Faire Pay Comms Hub](https://app.notion.com/p/3682efb5c25a806099faf331c36eb416)
aligned with the `backend` repo, the `frontend` repo, and Braze, by proposing
changes into the [Change Set](https://app.notion.com/p/3e62efb5c25a803da068e7fd8b83c091)
page for a human to apply.

**This automation never edits a Comms Hub row.** A writing run adds a dated
toggle to the Change Set page and sends one Slack summary. Applying a proposal
is a human step.

Run every command from this skill's directory; every path below is relative to
it. You are the orchestrator the other files refer to, and
`references/braze-reader.md`, `references/adjudicator.md`, and
`references/verifier.md` are the briefs for the subagents you delegate to.

## Resolve the mode first, before anything else

Read the prompt you were invoked with: the message that invoked this skill, which
for a scheduled run is the automation prompt. The mode is decided by the prompt's
**first non-empty line**, which must be **exactly** one of these tokens with
nothing else on the line:

| First line              | Mode               | Change Set append     | Slack                           |
| ----------------------- | ------------------ | --------------------- | ------------------------------- |
| `MODE=LIVE`             | `live`             | yes, to the live page | post to the channel             |
| `MODE=DRY_SEND_RESULTS` | `dry-send-results` | yes, to the dry page  | DM the authenticated Slack user |
| anything else           | `dry`              | no                    | nothing                         |

`MODE=DRY_SLACK` is accepted as the former name of `MODE=DRY_SEND_RESULTS`.

In chat, a first line that is only `/faire-pay-comms-sync` is the invocation,
not the prompt: skip it, and the next non-empty line is the one that decides.

Everything that is not an exact match is a **dry** run. That includes an absent
token, `mode=live`, `MODE = LIVE`, "run this for real", and — deliberately — any
mention of a token in the middle of a sentence. Requiring the token to stand
alone on the first line means prose _about_ the mode can never select it, so a
prompt saying "this is not a MODE=LIVE run" stays dry.

Print this as your first output, and do not skip it:

```text
mode=<dry|dry-send-results|live>  (first line was: "<the prompt's first non-empty line>")
```

Every mode reads for real — Notion, Braze, and all three scripts. A dry run that
skipped the Notion read would emit proposals with nothing to compare against.
What the mode changes is only what gets **written**. `dry-send-results` is "dry"
in that the pod is not notified and the comms databases are untouched, not in
that nothing is written: the point is to produce the real artefact and review
it, including how the Slack message renders.

**No mode other than `live` may post to the channel**, and no mode may write to
a Comms Hub row.

## Steps

### 1. Locate the repos and record the SHAs

Both repos must be checked out. Record `git rev-parse HEAD` for each; they are
stamped into the Change Set entry. Read **`main`** in both.

Merged is not deployed: a comm can be on `main` and not yet reaching retailers.
That skew is accepted, which is why the SHA is recorded rather than hidden.

Then find the **previous run's backend SHA**, the baseline the `Cadence`
tripwire diffs against. Fetch the Change Set page this mode writes to
(`NOTION.changeSetPage` in `lib/config.ts`; a dry run uses `live`). The newest
run is the first toggle whose summary is a date, and a later run on the same day
is appended below an earlier one, so the baseline is the backend SHA on that
toggle's **last** `Source:` line. The undated "Templates" toggle is not a run,
wherever it sits on the page: its `Source:` line is an example, never a
baseline. With no dated toggle there is no baseline, so omit `--since-backend`
without fetching anything.

Check the commit is in the checkout with
`git -C <backend-root> cat-file -e <sha>^{commit}`. If it is not,
`git -C <backend-root> fetch origin main` (adding `--unshallow` when
`git rev-parse --is-shallow-repository` prints `true`) and check again. A
baseline that still cannot be found is not worked around: pass it anyway, and
the run reports that `Cadence` was not checked.

### 2. Extract the code-side inventory first

```bash
node scripts/extract-inventory.ts \
  --backend <backend-root> --frontend <frontend-root> \
  --out inventory-code.json
```

Run this **before** Braze. Its `brazeSenders` array lists each Faire Pay Braze
sender with its event name and every token spelling worth searching, which is
what the Braze reader matches message bodies against. Pass that array to the
reader as-is — it already carries both the parsed property field and the
naming-convention fallback, so there is nothing to derive.

### 3. Read Braze and resolve Connected Content

Delegate to `references/braze-reader.md`, passing the tokens from
`inventory-code.json`. It writes `braze.json`.

Do not load the Braze namespace yourself. It is ~300KB of schema and contains
about twenty **write** tools. The same goes for `google-sheets`, whose
`modify_google_sheet` would edit live email copy. The subagent exists to keep
both surfaces out of your context.

### 4. Re-extract with Braze attached

```bash
node scripts/extract-inventory.ts \
  --backend <backend-root> --frontend <frontend-root> \
  --braze braze.json --since-backend <baseline sha> --out inventory.json
```

Omit `--since-backend` only when step 1 found no previous run. The output's
`cadence tripwire:` line says whether the tripwire ran; when it did not, the
Slack summary says why.

**If this exits non-zero, stop.** A failed assertion means a source path moved
and the inventory is untrustworthy. Report the failed assertions in Slack (the
payload renderer already formats this case) and do not append proposals to
Notion — a run that found nothing because it looked in the wrong place must not
read as "no changes".

### 5. Read the three Notion databases

Query each data source and write `notion.json` as an array of:

```json
[
  {
    "url": "...",
    "channel": "emails",
    "syncKey": "...",
    "fields": { "Subject": "...", "Active": true }
  }
]
```

The data sources are `NOTION.dataSources` in `lib/config.ts`, and every mode
reads the same three: the Hub is the one source of truth, whichever page the
run writes to. Notes:

- All three databases carry the composite key in a `Key` text property. Read it
  into `syncKey`.
- `Active` is a checkbox: map `__YES__` to `true`, `__NO__`/null to `false`.
- The emails database also carries a `Source` select (`Code` / `Braze`). Read it
  as a plain string. Reconcile uses it as the only cross-check on the key
  itself, so do not omit or normalise it.
- A `Key` of `N/A` marks a row as deliberately untracked. Pass it through as-is;
  reconcile drops those rows from the output. Do not filter them out yourself —
  it still reports one whose `Active` is checked, which is the one contradiction
  worth surfacing.
- Pass every property through even if this automation does not write it —
  reconcile needs the current value to compute `old`.

### 6. Reconcile

```bash
node scripts/reconcile.ts \
  --inventory inventory.json --notion notion.json \
  --sha-backend <sha> --sha-frontend <sha> --out changesets.json
```

This is all the set arithmetic. Do not compute differences yourself, and do not
second-guess its output — if a join looks wrong, the fix belongs in
`lib/naming.ts` or `lib/config.ts`, not in your reasoning.

### 7. Adjudicate

If any changeset contains a field with `"disposition": "propose"`, or carries a
non-null `blocked`, delegate to `references/adjudicator.md` with **only those
changesets**. It returns the same JSON with its answers filled in. Merge its
output back into `changesets.json`.

Skip this step when every field is `auto` and nothing is blocked.

### 8. Verify

Delegate to `references/verifier.md` with `changesets.json`. It re-derives every
citation and drops any field whose cited line does not support the value. Use
its output as final.

### 9. Form the payload

```bash
node scripts/form-payload.ts --changesets changesets.json --mode <dry|dry-send-results|live>
```

Pass the mode you resolved under "Resolve the mode first". An unrecognised
value is a hard error rather than a silent downgrade to dry. Print the full
stdout verbatim — this is the byte-exact payload, and printing a summary
instead defeats the purpose of a dry run. Also print `inventory.json` so a wrong proposal can be traced to either
a mis-parse or a mis-judgement without re-running.

The payload's `slack.deliverTo` restates the destination for this run
(`none`, `authed-user-dm`, or `channel`). Follow that field rather than
re-deriving the mode here.

### 10. Deliver

If the payload is empty (`"empty": true`), append nothing and send nothing, in
every mode.

On `dry` there is nothing to do. Both other modes append to Notion **first**, so
whichever Slack message goes out already points at an entry that exists.

#### Step A — append to the Change Set page

Skip when `notion.deliverTo` is `"none"`. Otherwise use the page in
`notion.pageId`, never a hardcoded id: `dry-send-results` and `live` read
different config entries and are expected to point at different pages.

1. Fetch the page and look for a toggle whose summary is today's date. The
   summary is a Notion date mention, so the fetch returns mention markup, not
   the ISO string in `notion.toggleTitle`: match on the date the mention
   carries, never on the text.
   - **No toggle for today** — `notion-update-page` with
     `command: "insert_content"` and `position: {"type": "start"}`. Wrap the
     body in a toggle whose summary is a date mention of
     `notion.toggleTitle`. Newest first: the page is
     read far more often than it is written, and the entry someone wants is
     almost always the last run's.
   - **A toggle for today already exists** — `notion-update-page` with
     `command: "update_content"`, using the toggle's current text as `old_str`
     and that same text plus your new body as `new_str`. `insert_content` would
     put the body at the page end, outside the toggle.

**Never use `command: "replace_content"` on this page.** It rewrites the whole
page from a string you composed, which puts every previous entry at risk of a
transcription error. `insert_content` and `update_content` are the only two
commands this automation may use.

Never create a second toggle for a date that already has one — a retry, or a
manual run on a day the schedule already fired, would otherwise silently
duplicate the entry.

Paste `notion.markdown` through **unaltered** apart from the database
substitution below. Do not add an evidence list, a skipped list, or a summary of
your own — those sections were deliberately cut, and their counts reach a human
through the Slack message.

##### Building each new-comms database

`notion.markdown` carries a `{{DATABASE:<channel>}}` token where each database
belongs, and `notion.newRows` carries everything needed to build it. For each
group in `notion.newRows`, in order:

1. `notion-create-database` with `schema` as given, `title` set to
   `databaseTitle`, and `parent` the Change Set page. Pass the DDL through
   verbatim — it mirrors that channel's Hub schema, including the `Source`
   select options and the unused `Screenshots` file column, so that a row pasted
   from here lands in the right Hub column **by name**. Keep the returned
   database URL and data source id.
2. `notion-create-pages` with `parent` the returned `data_source_id`, one page
   per entry in `rows`. Each entry is already a property map for that schema;
   send it as-is.
3. Configure the view so the table reads like the Hub's. A new database has one
   default view; `notion-fetch` on the database returns it under `<views>`.
   Call `notion-update-view` with that `view://` id, `configure` set to the
   group's `viewConfigure`, and `name` set to `viewName` when it is not null.
   Pass the DSL verbatim — it is copied from the matching view in the page's
   "Templates" toggle, and the column order and sorts differ per channel.
4. Replace the group's `placeholder` in the body with
   `<database url="<returned database url>" icon="<icon>">…</database>`,
   using `databaseTitle` as the tag's text.

**Only ever name a database this run created.** The tag moves the database it
names to where the tag sits, so naming a Hub database would move it out of the
Comms Hub.

Leave no `{{DATABASE:` token behind; an unsubstituted one means a database was
never created and its new comms are silently missing from the page.

#### Step B — deliver the Slack message

Follow `slack.deliverTo`:

- **`"none"`** — send nothing.
- **`"authed-user-dm"`** — resolve the authenticated user with
  `slack_read_user_profile`, passing **no** `user_id` and
  `response_format: "detailed"`. It defaults to the current user, and the
  detailed form includes the `User ID:` line where the concise form does not.
  Never hardcode a user id: the authenticated principal is whoever set the
  automation up, and may not be you. Then `slack_send_message` with `channel_id`
  set to that user id, which opens a DM, and `message` set to `slack.dmText` —
  not `text`, because `dmText` carries the header saying it was not posted to
  the channel.
- **`"channel"`** — post `slack.text` to `slack.channel`. One message, no
  thread, no tagging. Do not use `slack_send_message_draft`: there is no
  interactive reviewer to hand a draft to.

## Hard rules

- **Never write to a Comms Hub row**, in any mode. The only Notion writes are
  to the Change Set page, and only on `live` and `dry-send-results`; `dry`
  writes nothing.
- **Never post to `slack.channel` outside `live`.** `dry-send-results` delivers
  to the authenticated user's DM and nowhere else.
- **Never reshape `notion.markdown`.** It matches the Change Set template
  exactly: two finding sections and nothing else. The only edit permitted is
  swapping each `{{DATABASE:<channel>}}` token for the `<database>` tag of the
  database you just created.
- **Never point a `<database>` tag at a Hub database.** The tag moves whatever
  it names, so naming a Hub database would move it out of the Comms Hub and into
  the Change Set page. Only ever name a database this run created.
- **Never call a Braze write tool.** The list in `references/braze-reader.md` is
  the complete set of Braze tools you may use; everything else in that
  namespace is out of bounds.
- **Never invent a value for `Cadence` or `Screenshots`.** See
  `references/field-policy.md`. `Cadence` proposals carry a "re-read this" flag
  and no replacement text, on purpose.
- **Never propose `Active = Yes` for a code-delivered comm on an existing row.**
  Notion's `Active` means "reaching retailers", a superset of
  `EmailTemplate.active` — one email is `active = true` while going out only via
  backfill — so a hand-set value stands. For Braze rows Yes _is_ derivable, but
  only from real entry traffic, never from `enabled` alone.
- **Every create must leave step 7 with an `Active` decision.** There is no
  prior value to respect and an unanswered field pastes as unchecked, which
  asserts the comm reaches nobody. The adjudicator answers it from the send
  path; `form-payload.ts` names any create that still has not been answered,
  and that is a defect to send back through step 7, not one to default away.
- **Never sync copy from a Braze asset with `has_post_launch_draft: true`.**
  What the API returned is not what is sending.
- **Never emit raw Liquid as copy.** When a message uses Connected Content, the
  text comes from the Google Sheet or the field is left empty.
- **Never propose archiving or deleting a row.** A documented-but-dead comm is a
  valid state; the Hub has several deliberately.
- **Do not "clean up" prose you do not recognise** in `Handler / fetcher` or
  `Template / compiler`. Push notifications are deliberately out of scope and
  are referenced in that prose.

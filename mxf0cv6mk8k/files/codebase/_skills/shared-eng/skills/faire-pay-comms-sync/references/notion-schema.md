# Notion schema

`lib/config.ts` holds the machine-readable copy; this file explains the parts
that are not obvious.

## Pages

| Page                                            | Id                                 |
| ----------------------------------------------- | ---------------------------------- |
| Faire Pay Comms Hub                             | `3682efb5c25a806099faf331c36eb416` |
| Change Set, written by `live` runs              | `3e62efb5c25a803da068e7fd8b83c091` |
| Review page, written by `dry-send-results` runs | `3c72efb5c25a8041a1e9c0afd57f32a5` |

The two Change Set pages are the only pages this automation writes. Every mode
reads the Hub's databases below, whichever page it writes to.

## Databases

| Channel       | Data source                                         | Title property |
| ------------- | --------------------------------------------------- | -------------- |
| Emails        | `collection://e842efb5-c25a-83aa-bb49-87968696f91e` | `Email`        |
| Notifications | `collection://34f2efb5-c25a-8252-a043-87cb19062756` | `Notification` |
| SMS           | `collection://ea12efb5-c25a-836c-9c5b-870b866806ed` | `SMS`          |

### Emails

`Email` (title) · `Subject` (text) · `From` (text) · `Source` (select) ·
`Active` (checkbox) · `Cadence` (text) · `Template / compiler` (text) ·
`Screenshots` (file) · `Key` (text)

`Source` is `Code` or `Braze`. Emails are the one channel fed by both delivery
paths, which is why only this database has the column: SMS is entirely Braze
today and notifications entirely code, so it would carry no information there.

`From` holds a **bare address** — `fairepay@faire.com`, `hello@email3.faire.com`
— with no display name and no `mailto:` link. Braze reports a sender as
`Faire <hello@email3.faire.com>`, so the extractor strips the wrapper for this
channel. SMS `From` is a different thing entirely: a long code plus the Braze
subscription group that decides who can receive the message, kept whole.

### Notifications

`Notification` (title) · `Message` (text) · `Active` (checkbox) ·
`Cadence` (text) · `Handler / fetcher` (text) · `Type` (text) · `Key` (text)

`Type` holds the fully-qualified `RetailerUserNotificationType.FAIRE_PAY_*` for
humans. It is **not** the key: after the variant split, three Payment Failed rows
share one type, so `Key` is a separate property here too.

### SMS

`SMS` (title) · `Message` (text) · `From` (text) · `Active` (checkbox) ·
`Cadence` (text) · `Template / compiler` (text) · `Key` (text)

## The Change Set entry

One toggle per calendar day, newest first, its summary a Notion date mention.
Nothing in the page structure stops a second toggle with the same date, which
is why the orchestrator merges into an existing one.

Each entry matches the page's "Templates" toggle: a `Source:` line,
`## New comms with no row`, `## Rows that changed`, and nothing else. Orphans,
skips, and per-row evidence are cut. Orphan and skip counts still reach a human
through the Slack summary, a dismissed changeset is dropped and counted nowhere,
and the full detail stays in `changesets.json` and the printed payload, which
are the audit trail. The one addition is the failed-assertion banner: the
template depicts a healthy run, and dropping the banner would let an unreliable
one look clean.

New comms render as one **database per channel**, so applying them is a
database-to-database paste that aligns columns by name. A pasted Markdown table
arrives as text mapped by position, and a pipe in the copy can break the row.
Each schema mirrors its Hub counterpart, `Screenshots` included even though
nothing populates it, because the closer the two schemas are the cleaner the
paste.

The script cannot create a Notion database — that is MCP-only — so the work is
split. `notion.markdown` carries a `{{DATABASE:<channel>}}` token where each
database belongs, and `notion.newRows` carries the DDL, the title, the icon, the
view, and the rows as property maps. The orchestrator builds each database and
swaps the token for a `<database url=…>` tag. That tag moves the database it
names, so it must only ever name one the run created.

In the rows:

- **The title is a descriptive name**, derived from the identifier and rewritten
  by the adjudicator. The `Key` fills it only when no name survives, since an
  untitled row is impossible to tell apart in a batch.
- **`Cadence` and `Active` are filled in.** On a new row a blank cell is a claim
  — no schedule, not reaching retailers — so the adjudicator answers both from
  the send path. `references/field-policy.md` covers how each is settled.
- **Empty values are omitted** rather than written as empty strings, so a
  missing subject reads as missing rather than as deliberately blank.

A new row's citations, reasoning, and warnings appear neither in the row nor on
the page, which is why the adjudicator is not asked for reasoning on a create.

## Rows marked `Key: N/A`

`N/A` is a human saying "I have seen this row and it is not for you" — a retired
Braze campaign kept for the record, say.

Such rows produce no output. They are distinct from an empty `Key`, which means
nobody has keyed the row yet and is still worth reporting: keyed literally, every
such row would collide on the string `N/A` and report as needing a split, which
is worse than the noise the marking was meant to stop.

The single exception is `Active` being checked. `N/A` with `Active` unchecked is
a coherent pair — retired, documented, untracked — and stays silent. `N/A` with
`Active` checked is a contradiction: a live comm that nothing verifies. That is
the one status change the automation can still detect without a join, so it is
the one thing it reports.

## The key scheme

`<entity>#<variant>`, uniform across all three databases.

| Delivery             | Entity                          | Variant                                             |
| -------------------- | ------------------------------- | --------------------------------------------------- |
| In-code email        | `EmailTemplate` enum value      | subject string-key suffix, entity echo stripped     |
| In-code notification | `FAIRE_PAY_*` enum value (bare) | `retailer_user_notification.` suffix, echo stripped |
| Braze email or SMS   | `*BrazeEventSender` class       | `<channel>_<message-id prefix>`                     |

```text
R_T_USA_2405_FAIRE_PAY_STATEMENT#statement
R_T_USA_2405_FAIRE_PAY_STATEMENT#payment_reminder
FAIRE_PAY_PAYMENT_FAILED#insufficient_funds
FAIRE_PAY_DEFAULTED#faire_pay_defaulted
FairePayThreeDayRecoveryBrazeEventSender#email_6312ed0d
FairePayStatementPaymentReminderBrazeEventSender#sms_c5013011
```

Namespace prefixes are deliberately dropped — keys need only be unique within a
database, so `RetailerUserNotificationType.` and `Braze:` would be noise.

### Why a composite key, and not just the enum

The enum is not unique per row, in three separate ways:

- `R_T_USA_2405_FAIRE_PAY_STATEMENT` drives **two** email rows — "Statement
  available" and "Statement payment reminder" — via two subject keys in
  `FairePayStatementEmailCompiler`.
- `FAIRE_PAY_PAYMENT_FAILED` has one type, one fetcher, one trigger, and **three**
  strings selected by `when (paymentFailureReason)`.
- One `FairePayStatementPaymentReminderBrazeEventSender` feeds **two** SMS rows,
  which differ only by a Canvas `decision_split` branch.

The variant is never invented by the agent. For in-code comms it is the
localization key, defined in source. For Braze it is the message id.

### Why the Braze entity is the sender, not the asset

Canvases get rebuilt and campaigns duplicated. Keying on the asset id would churn
every row underneath when marketing does routine work. The sender class is the
code-side fact: stable, greppable, outside marketing's control. The asset id and
event name live in `Template / compiler` as documentation.

The **message** id, not the step id, is the variant — a step's `messages` is a
map, so the message is the precise identity.

### Why a single-variant row still carries a variant

`FAIRE_PAY_DEFAULTED#faire_pay_defaulted` looks redundant. The alternative — a
bare entity when there is only one variant — means the day someone adds a second
string, the existing row's key has to be edited by hand, which is the exact
failure this design avoids. The redundancy is cosmetic; the stability is not.

### Why `Template / compiler` cannot be the key

It is free text, formatted inconsistently, and Braze rows carry no enum at all. Parsing it to pick a write target means
fuzzy-matching prose. `reconcile.ts` skips rows it cannot key rather than
guessing.

## State

The toggle history is also this automation's state store. There is no cursor
file: the newest dated toggle's `Source:` SHA is the baseline for the `Cadence`
tripwire, and a proposal that was applied simply stops appearing, because the
next run finds Notion matching code.

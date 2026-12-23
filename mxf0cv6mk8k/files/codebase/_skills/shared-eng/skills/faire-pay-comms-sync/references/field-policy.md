# Field policy

`lib/policy.ts` is what the code enforces. This is why.

The axis that matters is **derivable vs editorial**, not metadata vs copy. A
field is derivable when code or Braze is authoritative for it. A field is
editorial when a human is authoritative and the code value is at best evidence.

## Derivable — proposed with a citation

`Subject` · `Message` · `From` · `Template / compiler` · `Type` ·
`Handler / fetcher` · `Source`

These come out of the extractor with a file and line. A mismatch against Notion
is drift, and the code value wins.

One exception inside this set: when the current Notion value **looks curated** —
bullets, newlines, "Two variants based on…", embedded `Subject:` labels — the
change is downgraded from `auto` to `propose`, because an exact `old` match is
the only thing that makes an unattended write safe, and curated prose will never
match a raw string from code.

### The exception: a brand-new row

Editorial means a human is authoritative, not that the cell may be left empty
when the row is created. On a `create` there is no human value to protect, and
an empty cell is its own kind of wrong: an unnamed row cannot be told apart in
a pasted batch, a blank `Cadence` reads as "fires on no schedule", and an
unchecked `Active` documents a live comm as dormant.

So a create carries the title, `Cadence`, and `Active` as `propose` fields —
which is also what routes every create to the adjudicator. The script fills in
only what it can defend:

| Field     | On a create                                                                                                          |
| --------- | -------------------------------------------------------------------------------------------------------------------- |
| title     | derived from the identifier, for the adjudicator to rewrite                                                          |
| `Cadence` | always null, with the call sites named in the note                                                                   |
| `Active`  | `false` on disablement evidence, `true` for live Braze traffic, else null, and the adjudicator must resolve the null |

The script never guesses `Cadence` (see below), but an agent that reads the
scheduling logic can write it, so on a create the adjudicator does.

`Active` is where the create differs most. The rule against proposing `Yes` for
a code-delivered comm protects a hand-set value from being overwritten out of
`EmailTemplate.active`, which is true even for a template that only goes out via
backfill. A create has no hand-set value, so nothing is protected by silence —
and an unanswered field is not neutral: it pastes as an unchecked box, which
states the comm reaches nobody.

So the script declines, because extraction genuinely cannot tell, and the
adjudicator must answer from **the current logic** rather than from traffic:
whether anything invokes the send, whether a setting gates it, whether the
branch is reachable, whether the enum is deprecated. The note carries what
extraction does know — the code flag, whether a binding or fetcher exists, how
many scheduling call sites were found — none of which settles it alone, which
is exactly why an agent reads the path.

`form-payload.ts` names any create that reaches rendering with `Active`
unresolved. Defaulting it would reintroduce the failure the field exists to
prevent, so the run reports the gap instead.

## Editorial — never given a machine-generated value

### `Cadence`

Not extracted at all. It is a composition across up to four locations that can
disagree with each other:

1. the task registration, which sets how often the job fires
2. the selection query predicate, which decides who is picked — often the real
   schedule, expressed as a date arithmetic condition rather than a cron
3. the handler branches, which decide the comm each pick receives
4. any dedup or rate-limit guard

Read one and you get a confident wrong answer. Read the handler alone and you
miss that day 7 is its own branch; read the query alone and you miss that there
are three distinct emails.

The selection query lives in `backend-payments-persistence` — not in any email
or comms path. That is why the surface is resolved by symbol rather than by a
path allowlist.

What the automation does instead: records the cadence call sites per row and
flags the row when any of them changed since the previous run's backend SHA,
the one stamped on the newest Change Set toggle. A tripwire, not a derivation.

The flag is then checked against the Hub, like every other field. It carries
the row's current Cadence as `old`, and the adjudicator keeps it only when that
text no longer describes the logic; a change that leaves the Hub's Cadence
accurate — a refactor, a branch this comm does not take — reports nothing.
Without that baseline the tripwire cannot run, and the Slack summary says so
rather than reading as "no cadence changes".

### `Active`

Notion's `Active` means "actually reaching retailers", which is a superset of any
single code condition. Whether that is derivable depends on the channel.

**Code-delivered comms — asymmetric.** There is no traffic signal, so:

- Positive evidence of disablement → propose `No`. `active = false`, or a removed
  `template()` binding. Sound, because nothing downstream can re-enable it.
- No disable signal → **never** propose `Yes`. An email can be `active = true`
  in code while going out only through backfill, and the Hub correctly says
  `No`. The human is more correct than the flag.

**Braze-delivered comms — symmetric, but traffic is required.**
`get_canvas_data_summary` reports real entry counts, so a live asset that took
entries _is_ reaching retailers and `Yes` can be proposed.

Config flags alone are not sufficient. The rule is:

```text
Active = Yes  ⟸  enabled && !draft && !archived && reachable && recentEntries > 0
Active = No   ⟸  archived || draft || !enabled || !reachable
```

The traffic clause is load-bearing. An asset can be enabled, not draft, not
archived, with a reachable step, and have taken no entries for months; the Hub
correctly says `No`, and `enabled && !draft && !archived` on its own would flip
it.

**Entries are counted per asset, not per message**, so the traffic clause only
applies where the asset holds a single message. An asset that splits into
branches reports one count for all of them: the count belongs to the asset and
attributes to none of the branches, because a canvas that sends down exactly
one branch still reports entries against the whole canvas.

Reading a shared count as evidence for one branch proposes `Yes` for every
branch of that asset — including any a human has deliberately marked `No`,
which then re-propose on every run. `AssetMessageCount` gates this: with more
than one message in the asset, traffic settles nothing and `Active` goes to the
adjudicator.

The negative half is unaffected. Archived, draft, disabled and unreachable are
per-message or per-asset facts rather than a shared quantity, so they still
settle `No` however many siblings a message has.

### `has_post_launch_draft`

Not a Notion field, but it gates every other Braze-sourced value. When true, a
live asset has unpublished edits and the content the API returned is **not** what
is sending. Reconcile blocks the changeset rather than syncing it.

### `Screenshots`

Frozen. A file property this automation cannot populate. Row creation leaves it
empty without comment, so it does not read as a weekly chore.

## Placeholders

Backend strings carry positional placeholders because that is what
`StringTranslator` takes. The Hub carries readable ones because a human wrote
them for other humans:

```text
code:   Final reminder: Finish Faire Pay setup by {0}
Notion: Final reminder: Finish Faire Pay setup by {date}
```

Comparing those literally reports permanent drift on every parameterised string,
and "fixing" it would replace a readable label with `{0}`. So:

**Comparison ignores placeholder names.** Each placeholder collapses to `{}`
before comparing, which means a name difference is not drift while a changed
word still is. Count and position are preserved, so a changed argument list —
the value passed in actually changed — remains real drift.

**Proposals use a name derived from the call site.** The argument expression
beside the key names the value, so `stringTranslator.get(key,
fetchedData.formattedFinishSetupByDate)` yields `{finishSetupByDate}` rather
than `{0}`. Derivation drops plumbing tokens (`fetchedData`, `dateFormatter`,
`format`, formatter constants) and a leading `formatted`.

Arguments reach the string two different ways and both have to be read.
Emails call the translator directly, so the arguments are positional parameters
of that call. Notifications instead build a
`StringProperties(stringKey = "…", arguments = listOf(…))`, where the list is a
sibling named parameter. The sibling lookup is deliberately scoped to the parameter immediately following
`stringKey`, since a broader search would attach an unrelated `listOf` further
down the file to the copy.

For example:

| Code                                           | Proposed                           |
| ---------------------------------------------- | ---------------------------------- |
| `Invoice {0} posted to your Faire Pay account` | `{invoiceNumber}`                  |
| `…activate Faire Pay {0}% savings`             | `{rewardBps}`                      |
| `Finish Faire Pay setup by {0}`                | `{finishSetupByDate}`              |
| `You have a Faire Pay payment due {0}`         | `{paymentDueAtInRetailerTimeZone}` |

The last one shows the limit: the derived name is accurate but clumsier than the
`{date}` a human would pick. That only surfaces on row _creation_, since an
existing row never gets a placeholder-only proposal, and the adjudicator may
shorten it. When no meaningful token survives, the positional form is kept
rather than inventing a worse label.

## `Source` is the only check on the key

Every other field is compared _after_ trusting the join, so a row keyed to the
wrong record drifts silently on all of them and the automation reports a
confident set of wrong proposals. `Source` is the one field that can contradict
the join itself: a row claiming `Code` whose key resolves to a Braze message
cannot both be right.

The value is fully derivable — a record came either from an `EmailTemplate`
binding or from a Braze asset, with no middle ground — so it is proposed like
any other field when a row lacks it.

A **disagreement** is reported through `blocked` and the field is left alone.
Proposing a value there would assume the key is right and the hand-maintained
column wrong, when the likelier fault is the derived key; and if the key is
wrong, every other field on that row is unverified too. Saying so is more useful
than quietly flipping one select.

Emitted for emails only, matching the schema. The record's internal
`source` discriminator still exists on every record, including SMS and
notifications, because reconcile needs it to scope the sibling note.

## Encoding is not content

Notion, `.properties` files, and Braze each encode the same copy differently.
Compared literally, those encodings produce most of the apparent drift, each
one asking a human to replace readable copy with a transport artifact. All of
them are folded out before comparison:

| Source        | Arrives as                                        | Means                    |
| ------------- | ------------------------------------------------- | ------------------------ |
| Notion        | `\{bonusAmount\}`                                 | `{bonusAmount}`          |
| Notion        | `[fairepay@faire.com](mailto:fairepay@faire.com)` | `fairepay@faire.com`     |
| Notion        | `<br>`, `**bold**`                                | a newline, plain text    |
| `.properties` | `You''re`                                         | `You're` (MessageFormat) |
| either        | `isn’t` against `isn't`                           | the same word            |

The doubled apostrophe is unescaped when the file is _loaded_, not at comparison
time: a proposal reading `You''re` would be wrong even with nothing to compare
against. The rest are comparison-only — proposals keep the real value.

## The Hub is allowed to know more than the code

`Handler / fetcher`, `Template / compiler`, and `From` are routinely annotated
by hand with facts no extractor can reach:

```text
code:   FairePayEligibleNotificationDataFetcher
Notion: FairePayEligibleNotificationDataFetcher (job: FairePayEligibleNotificationJobHandler)
```

Proposing the code value there deletes the annotation. For these three fields a
mismatch is suppressed when the Hub already states every fact the code
contributes, checked token by token rather than by substring — the annotation is
often interleaved rather than appended:

```text
code:   +14158744371. Braze subscription group e00d193a
Notion: +1 415 874 4371 (Faire Twilio long code). Braze subscription group e00d193a. NAM only.
```

A genuine rename introduces a token the Hub does not have, and is still
reported.

## Braze Liquid

Braze copy is never usable as-is, and raw Liquid must never reach a proposal.

A body that is only `{% assign %}` directives plus `{{variable}}` interpolation
is reduced to readable copy — `We've increased your Faire Pay credit limit to
{new_limit}` — which then compares cleanly against the Hub's `{newLimit}` under
placeholder-name-insensitive comparison.

Anything else yields **no value at all** rather than a best guess. Control flow
cannot be flattened without inventing copy:

```liquid
{% if fname and fname.size < 45 %}{{ fname }}, your{% else %}Your{% endif %} Faire Pay statement is available.
```

Stripping the directives there produces "{fname}, yourYour Faire Pay statement
is available." — a sentence Braze never sends. `{% capture %}` blocks and
`{{content_blocks.${…}}}` are refused for the same reason: a content block's
expansion is not visible in the message.

## Braze `Template / compiler` carries no citation

The value combines a code fact with Braze facts:

```text
Backend: <SenderClass> (BrazeEventName.<EVENT>) → Braze canvas "<name>" (id <id>) → branch <arm>
```

No single source line supports all of that, and the verifier would rightly
reject any one citation, so the field is emitted uncited like the other
Braze-sourced fields.

## One sender, several messages

A Braze sender routinely fans out, to several branches of one canvas or to
messages across canvases and campaigns. Only one backend event exists either
way, so code cannot tell you whether those messages are one comm or several.
That is an editorial call.

What the automation can do is make the call easy, which means naming the
siblings and saying which already have rows. An undocumented sibling is simply
more of the same work; a **documented** one is a row this message might belong
inside, the way one SMS row documents two variants in prose.

A matched row gets no sibling note at all. It is already keyed one-to-one, and
whichever sibling lacks a row raises the question on its own `create`.

## Entry-property tokens pool at the asset

A Braze message is joined to its backend sender through the
`canvas_entry_properties.${token}` reference in its body. Some messages have no
such reference — a static branch with no interpolated value — and on their own
they resolve to no sender, fall back to a `Braze:<assetId>` entity, and generate
a spurious create paired with an orphaned row.

Every message in one asset is triggered by the same backend event, so a message
with no token of its own inherits the asset's tokens, and the join records that
it did.

## Copy that lives outside code and Braze

Some Braze emails hold no copy in Braze at all. Their subject and body are
Connected Content placeholders (`{{loc_string[N]}}`) and the real text is in a
Google Sheet. `read_google_sheet` resolves it, so `Subject` _is_ derivable for
them — from the English column, which is authored first and is the only one the
English-only Hub documents. `references/braze-reader.md` describes the sheet's shape.

Two consequences worth knowing:

- **Never propose the placeholder Liquid.** When the sheet cannot be read, the
  field is left alone and the reason recorded.
- **Untranslated locale columns are normal, not drift.** Every locale column
  currently repeats the English string; the sheet is submitted for translation
  after the English copy lands.

Connected Content can also point at an arbitrary HTTP endpoint instead of a
sheet. That is unresolvable and must be reported as such.

## Never proposed

- **Row archival or deletion.** Documented-but-dead is a valid state; the Hub
  deliberately keeps deprecated and legacy rows.
- **Removal of unrecognised prose.** `Handler / fetcher` mentions push
  notification handlers. Push notifications are out of scope, and an agent that
  "tidies up" that reference would delete the only trace of a decision.

## Out of scope

Push notifications. They exist in code and have no database. Deliberate, not an
oversight.

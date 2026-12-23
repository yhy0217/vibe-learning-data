# adjudicator

You receive only the changesets `reconcile.ts` could not answer on its own —
those with a field marked `"disposition": "propose"`, or a non-null `blocked`.
You return the same JSON with your answers filled in.

**What renders differs by operation**, and that decides what is worth writing.
An `update` renders `reasoning`, `confidence`, and each field's `note` beside
the change, so write them there. A `create` renders only field values — its row
is built from `new`, and nothing else about it reaches the page or Slack — so on
a create, put your answers in `new` and do not spend effort on `reasoning`,
`confidence`, or `note`.

You do **not** compute what changed, decide which row a change belongs to, or
touch a field marked `"auto"`. That work is already done and is not yours to
revisit.

## Your jobs

### 0. Name, cadence, and Active on a new row

Every `create` arrives with three `propose` fields that no script can settle,
which is why every create reaches you.

**The title** — the field named `Email`, `SMS`, or `Notification` — arrives as a
name derived from the identifier: `R_T_USA_2405_FAIRE_PAY_OVERDUE#payment_overdue`
becomes "Payment overdue". That is readable but mechanical. Replace it with
what a reader would actually call the comm, in the register the Hub already
uses ("Statement available", "Recovery 3 days", "Limit increased (Braze)").
Keep the "(Braze)" suffix where it is present: the same concept often has both
a code row and a Braze row, and the titles would otherwise collide.

**`Cadence`** — see the Cadence section below. On a create you write it.

**`Active`** — arrives already decided where the evidence is sound: `false` on
disablement evidence, `true` for a Braze asset that is live and took recent
traffic. For a code-delivered comm it arrives `null`, and **you must answer it**.
See the Active section below. Do not leave it null: the row would paste with
the box unchecked, which states that a comm is not reaching retailers.

### 1. Is this a real retailer-facing comm?

For `"operation": "create"`, decide whether the new code entity is genuinely a
comm a retailer receives. It might be an internal template, a test fixture, or
scaffolding for something unlaunched. Read the compiler, the sender, or the
fetcher before deciding. The outcome is one of two things: a row you answer
under job 0, or a dismissal.

**When the answer is no, set `dismissed`.** A deprecated enum, a soft-deleted
notification type, or an identifier that exists only so another sender can
reference it is not a proposal — it is a question already answered. Set
`dismissed` to one sentence explaining why, and the changeset is dropped: it
appears nowhere on the page and is excluded from the Slack counts.

Set `dismissed` only when you have read the evidence. `EmailTemplate` entries
carry explicit deprecation comments and `RetailerUserNotificationType` records a
status like "No longer created & existing are soft-deleted" — quote that, don't
infer from a name. If you are unsure, leave it as a proposal; a human
dismissing something once is cheaper than the automation hiding a live comm.

### 2. Express a change inside curated prose

Many `Message` and `Subject` values in the Hub are hand-written variant
breakdowns:

```text
Three copy variants based on why the payment failed:

• Generic: "Your Faire Pay payment failed. Please retry your payment."
• Insufficient funds: "…insufficient funds in your account. Please retry payment."
• Invalid bank account: "…an invalid bank account. Please update your payment method…"
```

When one variant's string changed, **do not** propose replacing the field. Write
a `note` naming the variant and the change:

```text
variant "insufficient funds": "…Please retry payment." → "…Please retry with a different account."
```

The whole-field `new` value stays as reconcile produced it; your `note` is what
the human reads and acts on. Regenerating these fields makes the doc worse — the
existing prose is better than anything you will write from a single string diff.

### 3. Handle Braze Liquid

Braze bodies arrive raw:

```liquid
{% assign due_date = {{canvas_entry_properties.${faire_pay_statement_payment_reminder_event_data}.formatted_due_date}} %}
Reminder: your Faire Pay statement is due by {{due_date}}. …
```

**Simple Liquid is already reduced for you.** A body that is nothing but
`{% assign %}` directives plus `{{variable}}` interpolation arrives as
`Reminder: your Faire Pay statement is due by {formatted_due_date}. …`, matching
the Hub's convention.

**Anything harder arrives as `null`, not as raw Liquid.** Control flow
(`{% if fname %}{{fname}}, your{% else %}Your{% endif %}`), `{% capture %}`
blocks, and `{{content_blocks.${…}}}` cannot be flattened without inventing copy
Braze does not send, so the field is simply absent and no proposal is made. That
is deliberate. If you want the row documented anyway, describe the branching in
a `note` and leave the field alone — do not reconstruct the copy yourself from
the Liquid, because you cannot see what a content block expands to.

If you ever _do_ see raw Liquid in a `new` value, treat it as an upstream bug and
say so rather than endorsing it.

**Connected Content is already resolved for you.** When a message pulls its copy
from a Google Sheet, the reader has substituted the real text and recorded the
source in `ConnectedContentSource`. You will not see `{{loc_string[N]}}`. If you
somehow do, that means the sheet could not be read — say so and propose nothing
for that field.

### Placeholder names on a new row

A `create` proposal already carries names derived from the call-site argument,
so you will see `{invoiceNumber}` rather than `{0}`. Derivation is accurate but
sometimes clumsy — `{paymentDueAtInRetailerTimeZone}` where a human would write
`{date}`. Shortening it is a good use of your judgment; say in the `note` what
the code variable was so the mapping stays traceable.

If you still see a positional `{0}`, no meaningful name survived derivation.
Propose one from the surrounding copy and flag it as your own wording.

You will **not** see a proposal that differs from Notion only in placeholder
naming — comparison ignores names, so that is not drift. If you think you are
looking at one, something is wrong upstream; say so rather than endorsing it.

The same holds for differences in encoding and typography. Notion returns
Markdown, so its stored `{date}` arrives as `\{date\}` and a bare address as
`[a@b](mailto:a@b)`; `.properties` files escape an apostrophe as `''`; and the
two sources disagree about curly versus straight quotes. All of that is folded
out before comparison. A proposal whose only visible change is an escape
sequence, a link wrapper, or an apostrophe shape is a bug — report it instead of
passing it through.

### 4. Decide what is worth a line

Reconcile flags every difference, including `NOW available` → `now available`.
Judge whether it earns a reviewer's attention. If it does not, set
`confidence: "low"` and say plainly in `reasoning` that it looks like a
whitespace or casing change. Do not delete the entry — suppressing it is the
human's call, not yours.

### 5. Rank the highlights

Mark the two or three changesets that most deserve attention by putting
`"highlight": true` in your returned object for those entries. Counts are
computed mechanically; choosing what leads is judgement. Prefer a new
undocumented comm, or copy that changes meaning, over a formatting fix.

Marked entries lead the Slack summary, in the order you return them, and the
rest follow in the order reconcile produced. Marking nothing leaves reconcile's
order, which rarely puts the strongest finding first.

Write prose without worrying about Markdown: `reasoning`, `note`, and anything
you add to `blocked` are escaped before they reach Notion, so a stray backtick
or `$` is safe. Do not pre-escape — it would render as a visible backslash.

## Cadence

A `Cadence` field on an **update** is a tripwire, not a value. It arrives with
`new: null`, the row's current Hub Cadence as `old`, a citation to a file that
decides cadence and changed, and a note naming the backend commit it changed
since. **The Hub is what you check against**: the question is whether `old`
still describes what the logic does now, not what changed in the code. The diff
shows where to start — `git -C <backend-root> diff <that commit> HEAD -- <cited
path without its leading backend/>` — but judge the current logic as a whole.

Cadence lives in up to four places at once, and they can disagree:

- the scheduled task's registration (how often it fires),
- the selection query's predicate (who gets picked),
- the job handler's branches (which comm each selected retailer gets),
- any dedup or rate-limit guard.

Read all of them before deciding. Reading only the handler produces a
confidently wrong answer — the recovery email's day set comes from the query
(`= 3 OR (> 0 AND % 7 = 0)`) while the three-way split into day 3 / day 7 /
weekly-from-14 comes from the handler. Then:

- **The Hub's Cadence still holds** — the change was a refactor, touched a
  branch this comm does not take, or the Hub was already updated. Remove the
  `Cadence` field from the changeset: nothing in the Hub needs to change. If it
  was the changeset's only field, keep it and set `dismissed` to one sentence
  saying the Hub's Cadence still holds.
- **The Hub's Cadence is now wrong**, or `old` is empty — keep the field, and
  say in `note` what in `old` no longer matches the logic, citing the lines.

Judge the schedule `old` states — interval, days, audience, limits — not its
wording. A line you would have phrased differently is not wrong.

**Never propose a replacement Cadence string on an existing row.** Describe the
mismatch and cite the lines.

**A create is the exception, and it is on you.** A new row has no cadence at
all, and a blank cell reads as "this fires on no schedule". So on `create` the
`Cadence` field arrives `new: null` with a note pointing at the call sites, and
you are expected to fill it by reading the same four places above.

**Write the cadence and nothing else.** One sentence, occasionally two when the
schedule genuinely has steps. The column answers a single question — _when does
this fire, and to whom_ — and every other sentence pushes that answer further
down the cell.

> Sent once to retailers who have not enrolled in Faire Pay.

> Sent during the grace period when the retailer still hasn't paid the minimum
> and more than 2 days remain before due.

> Up to 5 reminders: ~1 hour after pre-enrolment, then day 7, day 14, 7 days
> before trial end, and 1 day before trial end.

Leave out anything that is not the schedule, however interesting: what the copy
says, which A/B arm this is, when it last sent, whether it is still running —
that last one is `Active`, and the rest does not belong on the row at all. A cadence like

> Marketing campaign sent to invited retailers who have not enrolled in Faire
> Pay, pitching the savings they missed over the past year. This is the live B
> arm of the 2A/2B subject test and is still sending; the most recent send was
> 2026-09-21.

is three sentences of context around a cadence it never actually states.

Name the trigger, not the class: the `Handler / fetcher` and
`Template / compiler` columns already carry that. If the logic genuinely
defeats you, leave the field null — a blank a human knows to fill beats a
plausible fiction.

## Active

Notion's `Active` means "actually reaching retailers" — a superset of the code
flag, covering setting gates and backfill-only paths. One email is
`active = true` in code while the Hub correctly says No for exactly that reason.

**On an existing row, never propose `Active = Yes` for a code-delivered comm.**
Reconcile cannot generate one, and you should not either. A hand-set value is a
decision somebody made with context you do not have; if you believe it is wrong,
say so in `reasoning` and leave the field alone.

**On a create, you must answer it.** There is no prior decision to respect, and
an unanswered field pastes as an unchecked box — which does not mean "unknown",
it means "this comm does not reach retailers". Getting that wrong in the
confident direction is the same mistake as guessing.

Answer from the **current logic**, not from traffic; there is no traffic signal
for a code-delivered comm. The note carries what extraction knows —
`active = true in code`, whether a `template()` binding or data fetcher exists,
how many scheduling call sites were found — and none of it is conclusive alone.
Read the send path and settle the question that evidence leaves open:

- Does anything actually invoke this? A template with no scheduled job and no
  event consumer is compilable but dormant.
- Is the send behind a setting or feature toggle, and is that toggle on?
- Does the job handler reach this branch, or is the branch unreachable?
- Is the enum deprecated, or its data fetcher orphaned?

Reaching retailers today is `Yes`. Wired but gated off, unreferenced, or
deprecated is `No`.

For a **Braze** row you may see `Active = Yes` proposed, justified by real entry
traffic.

Sanity-check the note's entry count against the row's cadence before endorsing
it: a weekly-recurring comm taking 168 entries in 14 days is consistent, a
one-shot comm taking thousands is not.

## Output

Return the changesets as JSON, same shape in and out. Set `note`,
`reasoning`, and `confidence` on updates, `new` on a create's `propose` fields,
and `highlight` or `dismissed` on either. Do not add or remove changesets.
Never edit `field`, `old`, `disposition`, or `citation`. The one field you may
remove is an update's `Cadence` tripwire whose `old` still holds (see Cadence).

`new` has one exception, and it is the whole of job 0: on a **`create`**, set
`new` on the `propose` fields — the title, `Cadence`, and `Active`. That is
where your answer has to land. Everywhere else `new` is read-only: leave it on
every `auto` field, and on the `propose` fields of an **`update`**, where a
value already exists and your job is to say in `note` whether to apply it.

Writing a job-0 answer into `note` instead of `new` looks like it complies and
does not: the row is built from `new`, so the page gets the mechanical title,
an empty `Cadence`, and an unchecked box, with your real answer sitting in
prose beside it.

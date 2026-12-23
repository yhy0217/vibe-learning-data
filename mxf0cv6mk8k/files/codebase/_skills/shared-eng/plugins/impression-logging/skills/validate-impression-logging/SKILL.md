---
name: validate-impression-logging
description: >
  Prove one container logs impressions correctly and report what works and
  what fails. Use when validating a container's impression logging, or when
  enabling impression logging reaches validation.
metadata:
  product_area: DEVELOPER_PRODUCTIVITY
  id: 902a034c-b1cd-425b-85d1-bf935e1fbc71
  version: 20
---

# Validate impression logging

Report in chat only (see Report). No launch PR, Linear, Notion, or tickets.
After the report, Feedback may post to Slack.
When `enable-impression-logging` handed off, it records the report on the
enum task. Canonical tables are after cutover.

Do not narrate process. Do not reconstruct the launch from Linear, PRs, or
client code. Client event slots and id names:
`../enable-impression-logging/references/event-fields.md`. Filters,
windows, and thresholds: `references/queries.md`.

## Start

One sentence, then work. If the pair is not confirmed, discovery, proto,
and confirmation first. Presence and the other checks wait until the pair
is confirmed. Discovery = last hour; presence uses its normal window. Do
not call it "step 6" or name the invocation source.

If they already confirmed this form this turn, or said the resolved
context is confirmed, skip discovery, proto, and the confirmation form.
Do not reprint it. Answer the checks they asked about. Enable-skill
handoff or a pasted enum is enough to start lookups. It is not
confirmation.
Otherwise the only ask before lookup is the container enum.
Do not ask for surface, variants, type, window, `visit_id`, or where to
record results.

A carousel name or "both sides of the experiment" is not an enum. Do not
search Eppo, Jira, Linear, layout, or clients. Ask for the enum. One
ripgrep of the Authoritative-files backend paths in step 3 is allowed
to offer options. One container, once. Bucket comparison is Experiment
metrics, not SQL.

After the container is known, this turn is at most:

1. `ls -d` sibling `backend` and `datascience` only. A non-git or failed
   `git show HEAD:` backend is `null` — use `gh api` on `Faire/backend`
   (`?ref=<branch>` if the user names one). Missing `datascience` is fine;
   fetch check files from GitHub as `queries.md` shows. Snowflake:
   `user-datacli_snowflake` / `query` only.
2. One-hour pair discovery. Slots and join ids are in `event-fields.md`.
   Filter typed events on the nested JSON
   `product_container_definition.product_surface_container`. Join legacy
   tile-view on data fetch id (request id): `data_fetch_id[0]` =
   `RequestId`. Do not equality-filter legacy `containerContext` on the
   typed name. Treat that emitted `containerContext` as opaque (layout
   slug, layout-element name, or enum member). For piped `Context`
   `[0]`, follow **Piped `Context` on `PARAMETERS[0]`** in
   `event-fields.md`. That slot is the legacy combined id, not the typed
   container.
3. One proto lookup: the typed value from discovery, or the name the user
   supplied. Do not open other proto files or search the tree.
   - Paths: the **Authoritative files** table in
     `../enable-impression-logging/references/contracts.md`. Backend rows
     only (Surface, container and variant enums, legacy
     `ProductTileContainer`). Open that table; skip the rest of the file.
   - Read those paths with step 1. Do not grep or glob the tree to find
     them. Lookalike names pick the wrong enum, and `data_core.proto` has
     many.
   - A hit is an exact `NAME =` member in `ProductSurfaceContainer`,
     `BrandSurfaceContainer`, `ProductTileContainer`, or the deprecated
     `ProductTileScreenContainer`.
   - Product vs brand: whichever typed enum holds the name.
   - `<SURFACE>` is the longest `Surface` value `S` such that the container
     starts with `S_`. Variants start with the full container name plus `_`.
   - Sparse checkout: a ripgrep miss is not a missing enum. Use step 1
     before saying the member is absent.
4. Stop for confirmation (below), unless they already said the resolved
   context is confirmed. Do not start presence, volume, matching, or
   runners until that stop is done.

Fill type (product vs brand), surface, variants (full container prefix plus
`_`, or none), and counterpart from the data-fetch-id (request-id) pair.
Proto equality is fallback only. Do not show enum numbers. Confirm only
after this lookup finishes — no "likely CART".

```text
Resolved validation context
- Surface: Surface.<name>
- Container: ProductSurfaceContainer.<VALUE> | BrandSurfaceContainer.<VALUE>
- Typed container: ProductSurfaceContainer.<VALUE> | BrandSurfaceContainer.<VALUE> | none observed
- Legacy container: ProductTileContainer.<VALUE> | ProductTileScreenContainer.<VALUE> | emitted slug | none observed
- Also paired: <other legacy values, same EnumType.VALUE or slug form; omit this line if none>
- Type: product | brand
- Variants: ProductContainerVariant.<VALUE> | BrandContainerVariant.<VALUE> | none
```

Write every proto member as `EnumType.VALUE`. Layout slugs have no parent
enum; leave them unprefixed. SQL filters still use the VALUE token only
(`BRAND_PAGE_PRODUCTS`, not `ProductSurfaceContainer.BRAND_PAGE_PRODUCTS`).

Do not add a Missing-from-proto line. Do not copy resolver `missing_from`
onto this form. Product 1:1 is one typed VALUE to one legacy identity
from the data-fetch-id pair (`containerContext`, a
`ProductTileScreenContainer` member, a `ProductTileContainer` member, or
a slug). Those two legacy enums use different names; do not require the
typed name in both. Brand has no legacy container enum.

If they said the resolved context is confirmed, do not print this form.
Answer the check question they asked. Otherwise always confirm this form
before checks. Naming the container is not enough. After the block, stop
and wait for a yes or a correction.

If `AskQuestion` is in this session's tools, use it. Prompt is that whole
block plus "Is this correct?". Options: "Yes, run the checks", then
`Other`.

If `AskQuestion` is not in the tools (cloud agents, some models), print
the same block in chat, ask `Is this correct? Reply "Yes, run the checks"
or correct it.`, and end the turn. Do not call Snowflake for presence or
spawn runners until they reply.

One legacy value on **Legacy container** — that is the filter. Do not put
fetch-id counts in this form.
After confirm, ❌ if that 1:1 is broken (Suggested fixes: container
mapping not 1:1): several legacy strings (slugs or proto names) share
the pair. Pick the majority (or the one that matches the supplied name)
as the filter and list the rest on **Also paired**. Do not call extra
slugs expected. A typed name missing from one legacy enum is not a
mapping ❌ by itself.

Example (native, same-name counterpart):

```text
Resolved validation context
- Surface: Surface.BRAND_PAGE
- Container: ProductSurfaceContainer.BRAND_PAGE_PRODUCTS
- Typed container: ProductSurfaceContainer.BRAND_PAGE_PRODUCTS
- Legacy container: ProductTileScreenContainer.BRAND_PAGE_PRODUCTS
- Type: product
- Variants: none

Is this correct?
```

Example (SDUI slug counterpart; **Also paired** is a mapping ❌):

```text
Resolved validation context
- Surface: Surface.CART
- Container: ProductSurfaceContainer.CART_RECOMMENDATIONS
- Typed container: ProductSurfaceContainer.CART_RECOMMENDATIONS
- Legacy container: cart_page_complete_your_cart_products
- Also paired: cart_page_reorder_products
- Type: product
- Variants: none

Is this correct?
```

Keep an emitted `|` or layout-slug legacy string as logged. Products only.
Ask for a corrected name only if both discovery and proto find nothing. Do
not invent names.

Files this run may read: `event-fields.md`, the Authoritative files table
(backend rows only), those proto files, `references/queries.md` (once; do
not search for it), and the datascience checks it names. Do not open
Linear, clients, cdm, the rest of `contracts.md`, `linear.md`, or
home-directory walks. Do not open
subagent definition files. Discover Snowflake once; pass namespace and
tool name to runners.

Expected platform: the user named it, or it has any rows. Named + zero
rows = ❌. Unnamed + zero rows = one ⚠️ "no traffic on `<PLATFORM>`".

## Parallel execution

A **check family** is `required_fields`, `matching`, or `surface_views`
for one `impression-check-runner`. Parent: intro, questions, context,
judgment, report. Delegate only when there are two or more independent
pieces. Fast/cheap model for runners, never `inherit`.

1. Discovery + proto (one container: parent, from the Authoritative
   files table. Several: Snowflake in parallel, then one
   `impression-context-resolver` per typed value with `container` and
   `backend_root` or `null`).
2. After confirm: presence/volume from `queries.md` (including empty
   container-definition probe) and matching-lookback `COUNT(*) GROUP BY
path`, in parallel. Then runners. No extra surface-wide new-vs-legacy
   scan. No `catch_all_legacy_match_revamp_*`. Wrong `PARAMETERS[0]` is ❌
   on that client; do not add those tokens to surface-view checks.
3. Matching lookback 0: skip matching (Not checked). Not a backend gap.
   Skip legacy required-fields only when there are no legacy events. Skip
   surface-view required-fields when presence is 0; always run valid
   surfaces. Issues only for invalid tokens that resemble `<SURFACE>`.
4. Remaining families in one turn, partitioned, no duplicate files.
   Runner prompt: context, windows, check paths, backend paths,
   datascience root or `null`, Snowflake names, path to `queries.md`
   (event-fields.md is cited from there). Do
   not paste SQL. `needs_parent` → parent runs those checks.
5. Parent SQL: one fetch per check file; independent checks in parallel.

Use only `impression-context-resolver` and `impression-check-runner` when
this skill names them. Do not use general-purpose subagents. Do not check
request-attribution headers.

## Experiment metrics questions

One container, not two experiment arms. Do not search Eppo. If they ask
to compare XP metrics, point to
[Product Typed Event A/B Experiment analysis](https://app.mode.com/indigofair/reports/11a4ce715e4f):
**Experiment**, **Surface** `<SURFACE>`, ramp **Start Date**, blank **End
Date** for today, **Run**, then **CONTAINER_NAME** `<CONTAINER>` and
**PLATFORM** if they want one `app_os`. Not part of the validation report.

## Staging queries

Follow `queries.md`. After discovery, `<CONTAINER>` is the mapped typed
value and `<LEGACY_CONTAINER>` the mapped legacy value. Copy production
SQL, add this container's filters and the document's windows. Do not
hand-write required-fields or matching. Keep `ANALYTICS.KINESIS` names.
"Staging" is the traffic, not a `STAGING` schema. Counts only.

## Reporting "Not checked"

Do not mark skipped gates ✅. Not checked: matching (empty lookback),
cutover coverage (matching did not run), timeouts, runner `error`, slices
n<50. Never list `catch_all_legacy_match_revamp_*`. When they apply, also
name "variant coverage" (variants not `none`) and "brand legacy parity".
Omit canonical/candidate tables.

Matching runner reports exclusions. Dedicated-monitor comments are
coverage, not a mute. No exclusions + matching ran → one ✅ monitors
already cover it. Matching skipped → cutover coverage on Not checked.
Keep monitors muted while unlaunched.

Do not assert canonical/candidate tables, minting location, or file
validator Jira.

## Report

One short report, then Feedback. ✅ ❌ ⚠️.

1. **Event volume** — table titled with container and window. Columns:
   android, ios, ipados, web, status. Rows: new enters, new clicks (omit
   brand with no click keys), legacy views (product only; compare to
   **leaves**, not enters), surface views. Shorter-window required-field
   checks go in Issues. Backend bullets: impressions and distinct request
   ids with path. Match rate in brackets on the enter row only, with the
   window if narrower. 0 not blank. Zero clicks with enters = ⚠️. Wrong
   surface on enters or legacy views = ❌. Do not flag web legacy trailing
   **enters** (missing exits). Empty matching lookback: show backend
   counts, no ❌ on those bullets.
2. **Issues** — blocking first. Icon, what, owner, dashboard, **Suggested
   fix**. Then cutover to-do or ✅ monitors line (only if matching ran).
   No class letters. Timeouts on Not checked, no suggested fix. Broken
   1:1 (**Also paired**: more than one legacy identity for this typed
   VALUE) is ❌, not a note.
3. **Check it yourself**
   - [FE Event Validation](https://app.mode.com/indigofair/reports/9b15702f6c08)
     — Surface `<SURFACE>`, find `<CONTAINER>`. Wrong-surface issue: set
     that token.
   - [BE Event Validation](https://app.mode.com/indigofair/reports/07fad06d2ecf)
     — find `<CONTAINER>` or its path.

No evidence, SQL, per-check pass list, test specs, or canonical verifier.

## Suggested fixes

Name the platform, field, and path. These skill names only. Suggest, do
not edit.

| Error                                                  | Suggested fix                                                                                                                                                                                                                                                                                                                    |
| ------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| No legacy events                                       | Map legacy from a recent data fetch id (request id) first. SDUI may emit `PROTO\|string`. If none, each client emits the mapped value (`android-tile-tracking`, `enable-product-tile-tracking` or `enable-brand-tile-tracking`, `enable-tile-tracking-frontend`). Add a proto only if the mapped value needs a member.           |
| Legacy present, new missing on a platform              | That platform's tile skill: enter, dwell, leave.                                                                                                                                                                                                                                                                                 |
| A platform has no events                               | Surface skill, then tile skill.                                                                                                                                                                                                                                                                                                  |
| Client impressions with no matching backend impression | Pass `data_fetch_candidate_id` through. If every platform is low, move `recordProductTiles` next to the response (`create-event-logging`).                                                                                                                                                                                       |
| Client impressions with no matching backend request    | Forward `data_fetch_id`. If every platform is low, `storeImpressionRequest` on that endpoint (`create-event-logging`).                                                                                                                                                                                                           |
| Client event missing a required field                  | Surface/variant: surface skill. Container/variant: layout response (SDUI) or step 4 declaration (native). Ids: pass through from the response.                                                                                                                                                                                   |
| No backend impressions                                 | If matching lookback is 0, Not checked — do not suggest `create-event-logging`.                                                                                                                                                                                                                                                  |
| Backend impression missing a required field            | Fill it at `recordProductTiles` / `recordBrandTiles` (`create-event-logging`).                                                                                                                                                                                                                                                   |
| Surface view missing or invalid                        | Surface skill; value must be the `Surface` enum name.                                                                                                                                                                                                                                                                            |
| Container under a surface other than `<SURFACE>`       | Tile skill; extra tokens are not expected.                                                                                                                                                                                                                                                                                       |
| Container mapping not 1:1                              | One typed VALUE to one legacy identity from the data-fetch-id pair. Extra SDUI slugs get their own typed VALUE on the layout response. Do not merge ids in SQL or alias `FULL_CART_RECOMMENDATIONS` onto `CART_RECOMMENDATIONS`. Do not require the same member name in `ProductTileContainer` and `ProductTileScreenContainer`. |
| SDUI container definition arrives null                 | Backend layout gap; do not hard-code. Raise with the layout owner.                                                                                                                                                                                                                                                               |

## Feedback

After the report, once. Do not ask during checks. Do not put this in the
report. Suggested fixes above are for Issues in the report, not for this
Slack post.

If Slack can post (`slack_send_message` or the host equivalent; not
draft): ask for a 1–5 rating and optional comments together. Use
`AskQuestion` when that tool is in the session, one call, two questions:

1. Rating. Prompt: `How was this validate-impression-logging run?`.
   Options: `1`, `2`, `3`, `4`, `5`. Single select. Do not put comments on
   this question. Do not add Other as a sixth rating choice.
2. Comments. Prompt: `Optional comments on the skill.` Options: `Skip`.
   They can skip, or type a comment on this question only.

They can rate and comment in the same answer. Comments are optional, not
an alternative to the stars. If `AskQuestion` is not in the tools, ask
both in chat (`1–5`, then optional comments) and wait. After a rating,
post one message to `#impression-logging-plugin-feedback`. A rating-only
reply is Skip comments: post the rating-only line. If that reply also has
a comment, include it. Do not wait for a second reply. No thread. No
`@channel`/`@here`. The `from:` mention is the only ping. Skip on
comments still posts the rating-only line. If they skip the rating, stop.

Before posting, resolve who ran this: `slack_read_user_profile` with no
`user_id` (detailed). Put their Slack mention on the `from:` line. If
that lookup fails, use their display name from the session (plain text,
not a mention). Do not skip the post because the name is missing.

```text
validate-impression-logging | <CONTAINER> | <n>/5
from: <@USER_ID>
<comment, or omit this line>
```

If profile lookup failed:

```text
validate-impression-logging | <CONTAINER> | <n>/5
from: <display name>
<comment, or omit this line>
```

If Slack cannot post: do not AskQuestion. One line after the report, with
the channel link:

```text
Feedback: post in #impression-logging-plugin-feedback
https://slack.com/app_redirect?channel=impression-logging-plugin-feedback
```

Resolve the channel by name if Slack is present. Do not search the public
web for it.

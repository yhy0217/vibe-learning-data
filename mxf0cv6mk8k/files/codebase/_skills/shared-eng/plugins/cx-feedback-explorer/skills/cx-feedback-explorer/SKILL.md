---
name: cx-feedback-explorer
description: Build a filterable customer-feedback explorer for any topic at Faire, combining Zendesk, Salesforce and Decagon feedback into a single browsable artifact. Use this when someone asks what customers, brands or retailers are saying about a topic, or wants a feedback dashboard, VOC report or top-themes breakdown.
metadata:
  product_area: CX_OPS
  id: 32a93409-0477-472f-acc0-d856465e1637
  version: 1
---

# CX Feedback Explorer

Turns one sentence ("what are brands saying about Faire Direct, last 30 days") into a shareable artifact: every matching piece of feedback from four sources, each row AI-classified, with filters that work client-side over the embedded rows. Never fabricate feedback, quotes, counts or GMV. Every number on the page must trace to a row that came out of Snowflake.

> **Bundled resources.** `templates/explorer_template.html`, `templates/chartjs_block.txt`, `scripts/build.py`, `scripts/check_explorer.js` and `references/` ship alongside this file in the `cx-feedback-explorer` plugin. Use them for the Step 6 build and the Step 7 verification. The rebuild-from-scratch path in Step 6 applies only if they are somehow absent.

## Why the design is what it is (read once)

An artifact is a static HTML file. It has **no network access and cannot call Claude** in the Cowork desktop runtime (verified: `fetch` fails for every host, `window.claude` is undefined). So the page cannot re-query. The design that works: **pull a superset once, embed every row with its date, filter client-side.** Time windows, sources, themes, sentiment, blockers, account type and text search all become instant JavaScript filters over embedded rows. Only _new keywords_ or a _wider window than what was pulled_ need a rerun — requested in chat, never from a button on the page.

Two things make it repeatable across teams: a **shared classification schema** (bucket rule, sentiment scale, blocker definition, exclusion codes) and a **per-topic theme registry that is reused on every rerun**, so a row classified once stays classified the same way and trends are comparable week to week.

## Step 0 — Collect inputs (one clarification turn, maximum, then STOP and wait)

Required: **topic** (plain-language concept). Everything else has a default. If the request is explicit enough (topic + window, or topic + "same as last time"), skip the clarification entirely.

| Input             | Default                           | Notes                                                                                                      |
| ----------------- | --------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| Keyword expansion | derive 4–8 phrases from the topic | Show the exact list; it is the exact list used in SQL. Never silently add/remove terms after confirmation. |
| Window            | last 30 days                      | 90 days is fine for the SQL but ~2.5× the classification work; say so.                                     |
| Sources           | all four                          | Zendesk, Salesforce feedback, Salesforce objections, Decagon                                               |
| Scope             | brands + retailers                |                                                                                                            |
| Output            | artifact + file                   | Optional: Notion page (for scheduled runs)                                                                 |
| Mode              | fresh                             | `incremental` reuses a prior run's rows + theme registry (see Step 8)                                      |

If you show the defaults, **end your turn there**. Do not run queries in the same turn. Showing defaults and then proceeding anyway is worse than not asking.

## Step 1 — Keyword expansion and match patterns

Pick the SQL pattern per keyword shape — never default to `LIKE '%term%'`:

| Shape                                                         | Pattern                                   | Why                                              |
| ------------------------------------------------------------- | ----------------------------------------- | ------------------------------------------------ |
| Multi-word phrase (`shipping estimate`, `fulfilled by faire`) | `lower(text) like '%phrase%'`             | self-anchoring                                   |
| Single word ≥ 6 chars (`commission`)                          | `lower(text) like '%word%'`               | incidental hits rare                             |
| Acronym / ≤ 5 chars (`FBF`, `SPE`, `cart`)                    | `regexp_like(text, '.*\\bfbf\\b.*', 'i')` | `LIKE` matches `fbf_queue`, "special", "cartoon" |

**Snowflake gotcha:** `regexp_like` is full-string match. Without the `.*` wrappers, `'\\bspe\\b'` returns FALSE for "I love SPE features". Verified.

**Hashtag-style keys are labels, not text.** `#shippingestimate`, `#cm-shipping-cost-estimates`, `#fbf` return zero rows against these tables. If a user hands you keys like that, treat them as the _topic_, expand to natural-language phrases, and say you did.

**Always sample for concept collisions before committing.** Pull 30 random matches per phrase and read them. In the shipping run, `estimated shipping` also matched "estimated shipping **date**" — 145 of 323 raw rows (45%) were about delivery timing, not cost. Add a negative pattern for every collision you find, e.g. `and not regexp_like(text, '.*estimated shipping (date|time|window|timeline)s?.*', 'i')`, and record it in the synthesis you deliver in chat (the page has no methodology section).

Collisions come in two shapes. A **phrase collision** (shipping: "estimated shipping date") gets a negative pattern. A **keyword that is itself the collision** gets dropped: in the FBF run `shipbob` matched 438 Zendesk tickets, almost all WRO/URO/reconciliation email in the `1_maker_fulfilled_by_faire*` topic tree — operations, not feedback. Size each phrase separately (`count_if` per phrase in one query) before pulling; a phrase contributing hundreds of rows on its own is a collision until proven otherwise. Also check for **auto-generated templates** containing the phrase and exclude them in SQL — FBF's "Fulfilled by Faire support request from Messenger" was 223 of 346 phrase hits.

## Step 2 — Pull the superset (one query per source; keep each under 60 s)

Use whichever Snowflake MCP the session has (Cowork: `mcp__Snowflake_Oauth__sql_exec_tool`; Claude.ai: `mcp__claude_ai_Snowflake_Internal__snowflake_query` with `database: "ANALYTICS"`). Fully qualify every table as `analytics.<schema>.<table>`. An unqualified `cx.tickets` fails with "must specify the database". Run the four sources as **separate** statements — the Decagon `all_tags` flatten alone exceeds 60 s at 30 days and is not needed here.

Every row must come back with: `source`, `id`, **`date` (YYYY-MM-DD)**, `text` (≤ 900 chars), brand name/token, retailer name/token, `gmv` (trailing-12-month), native category fields, and a record URL. **No date → no time filter → the whole design fails.** Date columns: Zendesk `created_at`; Salesforce `created_date`; Decagon `coalesce(last_user_message_at, last_message_at, created_at)`.

GMV — two separate CTEs, never one composite-key CTE (fan-out):

```sql
with gb as (select brand_id,    sum(gmv_usd) g from analytics.canonical.brand_orders
            where revenue_recognized_at >= dateadd(month,-12,current_date()) and state != 'CANCELED' group by 1),
     gr as (select retailer_id, sum(gmv_usd) g from analytics.canonical.brand_orders
            where revenue_recognized_at >= dateadd(month,-12,current_date()) and state != 'CANCELED' group by 1)
```

Zendesk (`analytics.cx.tickets t`, join `analytics.canonical.brands b on t.brand_id=b.id`, `analytics.canonical.retailers r on t.retailer_id=r.id`) — apply the default exclusions in SQL:

```sql
where t.created_at >= dateadd(day,-<N>,current_date())
  and coalesce(t.is_internal_requester,false)=false
  and coalesce(t.is_autosolve,false)=false
  and (t.topic is null or t.topic not like '9_%')          -- Faire-initiated outbound
  and not (lower(array_to_string(t.tags,',')) like '%auto_solved%' or ... like '%auto_reply%'
           or ... like '%automated_%' or ... like '%macro%' or ... like '%auto_response%')
  and (<keyword patterns over lower(concat_ws(' ', t.subject, t.contents))>)
```

Also select `t.topic`, `t.topic_pain_score`, and `(lower(array_to_string(t.tags,',')) like '%jira_escalated%' or ... like '%bpo-jira%') as jira`.

Salesforce feedback (`analytics.salesforce.feedback_c f`): `coalesce(f.is_deleted,false)=false and coalesce(f.record_type_name_c,'')='Product Feedback'` (drops ~82% of rows — the rest is internal sales-ops "FYV Feedback"). Resolve brand/retailer via `analytics.salesforce.account a on f.account_c=a.id`, then `brands.token = case when coalesce(a.type__c,a.type,'UNKNOWN')='Maker' then coalesce(a.token__c,f.account_token_c) when coalesce(a.token__c,f.account_token_c) ilike 'b\_%' escape '\\' then ... end` and the mirror for retailers with `'Retailer'` / `'r\_%'`. Also select `f.account_owner_c` (BSM name) and `regexp_substr(f.gong_call_link_c,'https?://[^"< ]+')`.

Salesforce objections (`analytics.salesforce.objection_c o`): retailer-only; `o.objection_detail_c != 'No retailer objections identified in the transcript.'`; join `analytics.canonical.retailers r on r.token=o.account_token_c`; select `o.objection_category_c`.

Decagon (`analytics.decagon.conversation c`): text is `c.summary` (the bot's own summary — say so on the page); resolve via `analytics.canonical.users u on u.token=c.user_id` → `retailers r on r.id=u.owned_retailer_id`, `brands b on b.id=u.owned_brand_id` (100% of user_ids resolve to a user; not all users own an account). Category: `c.tags[0]:name` (Brand/Retailer — normalise **Brand → Maker**), `c.tags[1]:name` (area).

Large results come back to you as a file path — parse it with Python; never retype rows by hand.

**`sql_exec_tool` returns only the first partition of a large result.** Always read `resultSetMetaData.numRows` and `partitionInfo`; if `len(partitionInfo) > 1` you received fewer rows than exist (FBF run: 107 of 124 Zendesk, 33 of 43 Decagon on the first attempt). Keep each statement's result under ~90 KB uncompressed — split by date (`and t.created_at < '<mid>'` / `>=`) or by source — and `assert` partition count is 1 and row total equals `numRows` before classifying. Results of roughly 50–90 KB are saved to a file (parseable); smaller ones come back inline (not parseable) — if a small result must be parsed, add a `repeat('.',N)` padding column to push it over ~50 KB and drop the column after loading.

## Step 3 — Exclude, then read everything that is left

Programmatic exclusions happened in SQL. Now **read every remaining row** and assign exactly one of these codes to rows that are not genuine customer voice on the topic:

| Code            | Meaning                                                                                                                          | Shipping-run share |
| --------------- | -------------------------------------------------------------------------------------------------------------------------------- | ------------------ |
| `X_<COLLISION>` | topic-specific code from Step 1 (shipping: `X_DATE`; FBF: `X_ADMIN` for invoice-recipient changes and other admin-only requests) | 145 / 182          |
| `X_OUTBOUND`    | Faire-authored message: "Hi X, this is Y from Faire…", CX follow-ups, agent-only boilerplate                                     | 18                 |
| `X_BOILER`      | order-confirmation / template text containing the phrase                                                                         | 4                  |
| `X_OFFTOPIC`    | other keyword collision; user intent elsewhere                                                                                   | 13                 |
| `X_DUP`         | same account, same issue, same day (keep the richest one)                                                                        | 2                  |

Expect a high Zendesk exclusion rate (72% in shipping; 44% in FBF once the template was removed in SQL): tickets that merely _mention_ a feature vastly outnumber tickets that are _feedback about_ it. Chat transcripts often match only in the **agent's** reply — if the user's own words don't touch the topic, exclude. When the keyword sits past the first 900 chars, pull a 400-char window around the match with `regexp_instr` rather than guessing.

Excluded rows stay in the data with their reason. The page shows them on demand ("Show excluded rows") — that transparency is part of the deliverable.

## Step 4 — Classify every kept row against the taxonomy

**Shared schema (never changes per topic):**

- `bucket`: `product` if fixing it needs a product/engineering change; `gtm` if it's about whether the account keeps doing business on Faire (hesitation, cancellation, adoption, churn). Retailer "too expensive" → `gtm`; "estimate said X, charged Y" → `product`.
- `sentiment`: `Negative` | `Neutral` (| `Positive`, rare). Questions and how-to requests are Neutral even when about a problem.
- `blocker`: `true` only when an order was cancelled/abandoned/not placed, an adoption was refused, or the row explicitly claims lost sales.
- `text`: the real source text, truncated. Never paraphrase into the `text` field; never invent a quote.

**Per-topic theme registry:** 5–9 themes (`references/taxonomy.md` holds the current registries — shipping v1.0, FBF v1.1 after `P_CAPABILITY` was added because 18 rows fit nothing else), each `{id, label, bucket, desc}`, stored with the run under `taxonomyVersion`. On a rerun for the same topic, **load the previous registry and reuse it**; add a theme only if ≥ 5 new rows don't fit, bump the version, and note it in the page. Reference set for the shipping-cost-estimates topic (v1.0): `P_NOVIS` No estimate visible before commit · `P_MISMATCH` Estimate ≠ final charge · `P_ORIGIN` Ship-from origin, duties & VAT · `P_WEIGHT` Weight/dimension/pack-size inputs · `P_FREESHIP` Free-shipping/Insider not reflected · `P_HOWTO` How estimates work · `G_DETER` High estimate deters or cancels orders · `G_ADOPT` Blocks Ship with Faire adoption.

Write the classification as code (a dict of `id → (theme, sentiment, blocker)` plus a dict of `id → exclusion code`) and `assert` every row is covered before building. Print the summary (kept/excluded by source, by theme, by bucket, blockers, distinct accounts, distinct-account GMV) and sanity-check it before writing the narrative.

## Step 5 — Write the synthesis (chat / Notion only — NOT on the page)

The page carries no narrative block, no methodology section and no rerun button; it is data, filters, charts and tables only. Deliver the synthesis in your reply (and in the Notion page for scheduled runs). 5–7 short paragraphs, every number from the Step 4 summary, every account named with its real GMV. Lead with the largest theme, then the GTM/blocker concentration, then the accuracy/trust items, then fixable-input themes. Close with a "read this before trusting the counts" paragraph that states the exclusion rate, the concept-collision finding, and that tags are LLM judgment against taxonomy v X — this caveat lives in the reply, since the page no longer has a methodology section. Mention JIRA-escalation status for high-GMV rows where the data shows it.

## Step 6 — Render the explorer

Use the bundled `templates/explorer_template.html` + `scripts/build.py` (they splice Chart.js from `templates/chartjs_block.txt` and the rows JSON; `narrative`/`limitations` keys in `classified.json` are ignored by the page). If you must rebuild the page from scratch, it has to provide:

- Filter bar whose controls **all** work client-side: date start/end + presets, source checkboxes, bucket, sentiment, account type, blockers-only, show-excluded, theme chips, text search. Filter state persisted to `localStorage` in try/catch (works in both runtimes).
- Live KPIs: mentions, distinct brands/retailers, GMV over **distinct** accounts, blockers, excluded-in-window with reason breakdown.
- Live charts (inline Chart.js, no CDN): mentions over time stacked by bucket; by source (horizontal bars, click to isolate); sentiment donut (click to filter).
- Theme rollup table (mentions, accounts, GMV, %negative, blockers; click to filter), top accounts by GMV, and a full row table (real text, expandable, source link).
- **Nothing else.** No AI-synthesis block, no "how this was built" section, no refresh/rerun/escape-hatch button (owner's decision, 2026-09-02). Provenance stays visible through the subtitle (`N raw matches → K kept, X excluded`), the excluded-in-window KPI with reason breakdown, and the "Show excluded rows" toggle. Reruns are requested by talking to Claude, not from the page.

## Step 7 — Verify before delivering (non-negotiable)

1. **SQL cross-check of one window.** Pick a 7-day sub-window; count raw matches in SQL with the same patterns and date expressions; the page's `kept + excluded` for that window must equal it. (Shipping run: 16+3+1+47 = 67 both ways.)
2. Headless Playwright (`/opt/pw-browsers/chromium`, `--no-sandbox`, global `playwright` via `NODE_PATH=$(npm root -g)`): zero `pageerror`/console errors/dialogs; default KPIs equal the Step 4 summary; each filter changes counts to a Python-computed truth value; "show excluded" adds the excluded rows and a third timeline dataset; filter state survives reload.
3. Screenshot the top and the tables at 1400 px; fix any clipped columns before shipping.

## Step 8 — Deliver

`SendUserFile` the HTML (display `render`), then `mcp__remote-devices__create_artifact` with a topic-specific id (`cx-feedback-explorer-<topic>`); on reruns use `update_artifact` with a summary of what changed. If the bridge reports "no desktop-signed driving turn", retry once, then deliver the file and say the artifact push is pending. For scheduled runs also write a Notion page with the synthesis and the artifact id (verified working from unattended sessions).

**Incremental / scheduled mode.** Load the previous run's `classified.json`; pull only rows newer than its max date; exclude and classify only those, reusing the theme registry; merge; drop rows older than the window; rebuild. Prior classifications are never re-decided. Weekly is the right default cadence (30 days ≈ 141 kept rows for a broad topic; daily churn is noise). Scheduled runs inherit the _creator's_ Snowflake OAuth — ownership is per person; a 7-day token-longevity test is the first thing to run before promising anyone a weekly report.

## Anti-patterns this skill exists to prevent

Controls that look like filters but can't recompute. Counting from the verbatim sample instead of the full set. Literal hashtag keys as search terms. `LIKE '%spe%'`. Un-wrapped `regexp_like`. Unqualified `cx.tickets`. Skipping the collision sample (45% noise). Re-classifying old rows on every run. Pasting quotes from memory. Reporting "found N" without the exclusion count beside it. Putting a refresh/rerun button on the page at all — the page cannot refresh itself, and the owner has asked that it not pretend to.

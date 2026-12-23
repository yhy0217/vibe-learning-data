---
name: mobile-app-feedback-digest
description: >
  Produces the weekly customer-feedback digest for Faire's retailer mobile app pod and posts it
  to #app-cx-feedback. Run as part of a weekly automation or when explicitly asked to report
  customer feedback for the app pod.
metadata:
  id: f933f054-50dd-4282-b437-0f4c4a42da17
  version: 17
  product_area: AI_TOOLS
---

# Mobile App Feedback Digest

The weekly voice-of-customer digest for the **retailer mobile app pod**, posted to
**`#app-cx-feedback`**.

Two things make this hard, and both are your job: **most in-app feedback is not about the app**, and
**the same complaint recurs for months** unless someone counts it.

## Scope

This skill is **specific to the retailer app pod**. It is deliberately not parameterised by pod — the
surface taxonomy, the relevance rubric, and the corroboration sources are all app-pod knowledge and
should get _more_ specific over time. Edit them in place as the pod learns.

|                   |                                                                                                                                                      |
| ----------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| Channel           | `#app-cx-feedback` (`C0BQ0R84BBL`)                                                                                                                   |
| App               | `com.faire.retailer`                                                                                                                                 |
| Platforms         | `iOS`, `Android`, `iPadOS`                                                                                                                           |
| Window            | **rolling last 7 days** from run time                                                                                                                |
| Notion insight DB | [App Feedback Insights](https://app.notion.com/p/ce19e6146fd34d3b8ef33ebea994f25f) — data source `collection://20afeac6-48c2-436b-9be5-23ccba73a84f` |

**Out of scope:** the brand app (`com.faire.brand`, ~4 records/month — a different pod's surface) and
`web-retailer` / `app_os = 'web'`, the web feedback form. Exclude both explicitly; they share the same
source table.

No seeding, no backfill, no de-duplication across runs. Every run looks at the last 7 days and counts
what it finds. Running twice in a week double-counts those occurrences — that's accepted, so read
`Occurrences` as directional magnitude, not an exact tally.

### Run mode

**Default is dry-run.** Only run live when the trigger explicitly says `run: live`.

- **Dry-run (default).** Read Notion, Snowflake and Slack as needed to score and compose the digest,
  but **never create or update a Notion insight row and never post to `#app-cx-feedback`**. Render the
  _proposed_ Notion writes (each row you would have created or updated, its DRI record beside it) and
  the _proposed_ Slack message in the run output instead, so a human can inspect both before anything
  goes live. For a **new** insight, there is no real Notion page to link to yet — see Step 9 §1
  for the placeholder to use instead of a fabricated URL. Footer says `run: dry-run`.
- **Live (`run: live`).** Current write-and-post behavior: create/update Notion rows per Step 8,
  post to `#app-cx-feedback` per Step 9. Footer says `run: live` — unless Slack itself turned out to
  be unreachable, in which case the post never happened and the footer says `dry-run` instead; see
  `references/tool-resolution.md`.

This gate applies again at Step 8 (canonicalise) and Step 9 (compose/post) — it is restated there
because those are exactly the two steps that mutate something external.

## Sources

Two classes. The difference is whether the source can tell you what platform the customer was on.

| Source                                      | Volume/wk | Platform signal                                   | Handling                    |
| ------------------------------------------- | --------- | ------------------------------------------------- | --------------------------- |
| `analytics.production.mobile_app_feedbacks` | ~20–30    | **Yes** (`app_os`, `app_version`)                 | **Always include all**      |
| Zendesk structured mobile mirror            | ~4–5      | **Yes** (parsed header)                           | **Always include all**      |
| Decagon retailer conversations              | ~15,700   | **Guess only** (30m session majority; see Step 4) | Score → top N               |
| General Zendesk (unstructured)              | ~500k     | No                                                | Score → top N               |
| Grain interview clips                       | on demand | n/a                                               | Score → top N               |
| App Store / Play Store reviews              | —         | —                                                 | **Not available** (see end) |

The platform-tagged sources (in-app + Zendesk structured) are small and trustworthy — include
everything they return. Decagon's session-majority guess is **not** that class: never use it to drop
or keep a conversation, never as Step 3 app-specificity evidence, and never as in-app-grade platform
truth. The rest are large and untagged, so they get **scored for relevance and truncated to the best
few**. `N = 5` per run across all scored sources combined.

**There is no minimum.** If nothing clears the floor, say "nothing relevant from Decagon, Zendesk or
Grain this week" in one line and move on. Never pad to reach N.

### Retailer identity

Every source below carries a different retailer identifier — in-app feedback has `user_id`, Decagon
has `metadata:retailer_token`, the Zendesk structured mirror parses `user_token`, and general Zendesk
has `retailer_id`. Treat whichever one a record carries as **the** identifier for that record.

- **Dedup occurrences on that identifier within a run** — two records with the same identifier about
  the same problem count as one occurrence (the existing `user_id` rule, generalised to every source).
- **Missing identifier** (happens on some Decagon/Zendesk rows) → still count the record as an
  occurrence, but **never increment `Distinct retailers`** for it, and **never merge two
  identifier-less records** into the same retailer just because they look similar.
- **Never invent an identifier.** If a source returns none, leave it blank; don't backfill one from a
  name, email fragment, or another record's id.

## Step 1 — In-app feedback (always include)

Query in `references/queries.md#step-1--in-app-feedback-always-include`. Expect ~20–30 records/week
(12 iOS, 8 Android, 1 iPadOS is representative); under 10 or over 60 warrants a line in **Needs a
human** — usually a pipeline problem, not a shift in sentiment.

## Step 2 — Zendesk structured mobile mirror (always include)

Query in `references/queries.md#step-2--zendesk-structured-mobile-mirror-always-include`. Keep rows
whose parsed `app_os` is native **and** `app_identifier = 'com.faire.retailer'`. Dedup against Step 1
on **retailer identity and problem together**, not identity alone: a row is the same occurrence as a
Step 1 record only when its `user_token` matches that record's `user_id` **and** it describes the
same underlying problem. A matching retailer with a different problem (e.g. an in-app note and a
separate mobile bug ticket from the same retailer in the same week) is a distinct occurrence, same as
a `user_token` with no Step 1 counterpart at all — keep both, don't discard the ticket.

## Step 3 — Relevance scoring against the App Pod strategy

Everything from Steps 4–6 gets scored here. **Read the live strategy doc first** —
[App Pod Strategy / Operating Model](https://app.notion.com/p/3a42efb5c25a80869c58eb9058ab213e).
The summary below is current as of 2026-08-13; if the doc has changed, the doc wins and this rubric
should be updated.

**Strategy in one line:** solely the Faire retailer mobile app, purpose-built for how retailers want
to use it, closing app-vs-web gaps that accumulated without app-specific attention.

**The four focus areas this half:**

1. **Technical foundations** — codebase and velocity issues; the perception that the app is hard to
   build on.
2. **UI/UX foundations & experience improvements** — liquid glass, brand refresh, reusable
   components; raising look-and-feel to retailers' quality bar.
3. **A cohesive app vision & supporting IA** — which jobs and flows are optimised mobile-first,
   distinct from web; updated information architecture and navigation.
4. **Experiences the app is uniquely positioned to serve** — mobile-native bets: **voice-to-text,
   image search, push notifications**.

**Q3 roadmap tracks** — the operative execution framing:

- **Track 1** — design-led app overhaul: visual guide for what good looks like on mobile, IA and
  navigation rework, liquid glass and tab-bar updates.
- **Track 2** — eng-led app experience improvements: animations, native-specific integrations, and
  **mobile-centric flow improvements focusing on cart → checkout conversion**.

> **Note on cart → checkout.** The Product Strategy section of the doc lists closing the cart →
> conversion gap as a _non-goal_ owned by Order/Reorder, which contradicts Track 2. Per the pod lead
> (Alec Kazakova, 2026-08-13) **Track 2 is correct** — mobile cart → checkout flow friction is in
> scope and scores as strategic fit. If the doc is reconciled later, update this note.

**Ownership nuances that change routing, not relevance:**

- App pod is becoming review owner for **navigation, top/nav bar, animations, haptics**.
- **Push notifications are owned by the mobile growth team** (mid-audit, exploring a notification
  centre) even though they sit inside focus area 4 — so push feedback scores high on relevance but
  routes to mobile growth. Say both.
- Much app work lands on surfaces owned by other teams; the pod is explicitly **not** a review gate.

### The rubric — score each candidate 0–8

**Strategic fit (0–3)** — does it touch a focus area?

- `3` — mobile-native capability (voice-to-text, image search, push), navigation/IA, visual quality
  or design-system inconsistency, **mobile cart → checkout flow friction** (Track 2), or a concrete
  **app-vs-web gap**
- `2` — app UX paper cut, visual polish, confusing mobile flow
- `1` — app-experience shaped, but on a surface owned by another team
- `0` — no app-experience component

**App specificity (0–3)** — is it about _the app_?

- `3` — names the app, a phone/tablet, or a native-only feature (scanner, push, camera, haptics)
- `2` — describes behaviour only possible in the app
- `1` — ambiguous; could be web
- `0` — clearly web, or platform-agnostic marketplace feedback

**Evidence strength (0–2)** — how solid is the evidence?

- `2` — verbatim customer quote, identifiable retailer, reproducible detail
- `1` — paraphrase or a clear symptom without specifics
- `0` — secondhand, vague, or summary-only

**Floor: include only candidates scoring ≥ 5.** Rank by score, take the top 5. Score every candidate
against this rubric so ranking is defensible, but the post only ever shows the **focus area** a candidate
maps to (e.g. "Vision & IA"), never the numeric score — see Step 9's render rules. Ties break toward the
item with platform-specific evidence (in-app `app_os` or a Zendesk parsed header — **not** a Decagon
session guess).

Score conservatively. A `1` on app specificity almost never clears the floor on its own, which is the
intended behaviour: these sources are big, and their job here is to surface the occasional genuinely
relevant item, not to fill a section.

## Step 4 — Decagon retailer conversations (scored)

Score candidates per Step 3; the combined cap across Steps 4–6 is **N=5** (set in Sources above).
Query in `references/queries.md#step-4--decagon-retailer-conversations-scored`, including the
`retailer_identifier` fallback **and** the required 30-minute session-majority platform guess.
~15,700 retailer conversations/week, so prefilter before scoring and **state the cap in the footer**
— "Decagon: 300 of ~15,700 sampled." `summary` is Decagon's own summary, so evidence strength rarely
exceeds `1`. `undeflected`, `csat` and `reason_tag` size an insight's support cost.

**Platform guess (not a filter).** `metadata:user_device` is always `web` — see
`references/source-gotchas.md` #3. After sampling, join `metadata:retailer_token` →
`analytics.production.retailers` → `analytics.canonical.events` in the **30 minutes** before
`created_at` (SQL in Step 4b). Score every sampled row; the guess never drops one. Fill Notion
`Platform` and footer native totals only when native sessions (`com.faire.retailer`, distinct
`user_session_id`) **strictly outnumber** web **and** one native OS has **more than half** of those
native sessions. Otherwise leave `Platform` blank. Slack: `guessed iOS` (etc.) when this is the only
platform evidence. Do not copy `app_version` from the events join.

## Step 5 — General Zendesk (scored, with negative filters)

Query in `references/queries.md#step-5--general-zendesk-scored-with-negative-filters`, including the
negative filters and the `retailer_id` identifier. **Read `references/source-gotchas.md` first** —
gotcha #1 (`ds` is a full-history snapshot) and gotcha #2 (bare keyword matching is ≈0% precision,
which is why the negative filters exist and every hit is a candidate to be scored, never a finding)
both apply directly to this query.

## Step 6 — Grain interview clips (scored)

**Prerequisite:** finish Steps 1–5 and the new/spiking classification from Steps 7–8 (new = no
Notion row; spiking = 8b) before touching Grain. This step cannot run first.

**Hard stop before invoking:** `grain-research-analyst` (see its Quality bar) tells the user immediately
and stops if no Grain MCP (`mcp__grain__*`) is connected — it does not degrade gracefully. Check the
running tool list first (the same discovery step as the Snowflake fallback chain below). If no Grain
tool is present, **skip this step entirely** — don't invoke the skill — note `Grain: unreachable` in
the footer, and continue to Step 7.

If a Grain MCP is present, delegate to the **`grain-research-analyst`** skill rather than
reimplementing search — it enforces timestamped citations, which is what makes a clip usable in a
digest. Read `skills/grain-research-analyst/SKILL.md` for its exact input names, and always supply the
two inputs that skip its Step 0 clarifying questions:

- **Team / product area:** `Retailer app pod`
- **`filters.participant_scope: external`** — external retailers only, matching the exclusion below

Scope it to the surfaces of insights that are new or spiking, passing the surface name plus the
symptom as the research question(s), then score what comes back per Step 3. If no insight is yet new
or spiking, query the highest-volume surfaces from Step 1 instead.

Include a clip only when an **external** retailer discusses the mobile app specifically. Exclude
internal Faire meetings and partner/vendor calls entirely.

## Step 7 — Classify: scope, then surface

### 7a. Scope

Most in-app feedback arrives _through_ the app but is about the marketplace. In a representative week
the split was **8 app-experience records vs 13 platform/policy**. That ratio is normal. If you're
classifying nearly everything as app-experience, you're doing it wrong.

**`App experience`** — how the app _behaves_: a broken control, a confusing flow, a missing
capability, jank, a crash, a native integration misfiring.

**`Platform / policy`** — submitted via the app, but not an app issue. Route these; don't fix them:

| Category                                   | Route to                                                   |
| ------------------------------------------ | ---------------------------------------------------------- |
| Pricing & MSRP, wholesale / channel parity | Evaluate — tracked as `EVA-INS-0008`; **do not duplicate** |
| Push notification content / cadence        | Mobile growth (owns notifications)                         |
| Verification & account holds               | Trust / Onboarding                                         |
| Shipping & delivery                        | Fulfillment                                                |
| Credit & payment terms                     | Fintech                                                    |
| CX / support quality                       | CX                                                         |
| Assortment gaps                            | Supply                                                     |
| Trust & safety (e.g. review retaliation)   | Trust & Safety                                             |
| Marketplace feature ideas                  | Discovery                                                  |

### 7b. Surface — exactly one per insight

Native-only surfaces are marked 📱 — no web or Evaluate digest will ever catch those, so they matter
most here.

`Home / Feed` · `Search & Discovery` (📱 incl. image search, voice-to-text) · `Brand / Maker Page` ·
`Product Page (PDP)` · `Cart & Checkout` · `Orders` · `Reviews` · `Messaging` · `Insider` ·
`Payments & Payment Methods` (📱 incl. card scan) · `POS & Barcode Scanner` 📱 ·
`Account & Verification` · `Notifications & Push` 📱 · `Navigation & IA` 📱 ·
`Boards & Favorites` · `Faire Source` · `Help & Support in-app` ·
`App Performance & Stability` 📱 (jank, crashes, cold start) · `Visual Quality & Design System` 📱

If no surface fits, write `Home / Feed` as a **write-safe placeholder** (an unlisted string fails
the Notion select) and immediately add the row to Needs a human as `ambiguous surface — needs
reclassification`. Do not treat `Home / Feed` as the correct surface.

### 7c. Translate

Translate non-English feedback to English and keep a language tag — `(ES)`, `(FR)`, `(IT)`. Roughly a
fifth of app feedback is non-English. Quote the translation, never a paraphrase.

## Step 8 — Canonicalise into the Notion insight table

**Dry-run gate applies here — see Run mode above.** Work out the Notion writes, render them (redact
PII, including `Evidence` quotes). Call the write tool only on `run: live`.

The table is **App Feedback Insights**, a database under the App Pod page. Full schema, the fixed
select options, and the found/not-found write rules are in `references/notion-schema.md` — read it
before writing a row; a mismatched select-option string fails the write. In short: search for a row
describing the **same underlying problem** (match on the problem, not the wording); found → increment
`Occurrences`, append to `Evidence`, union any newly observed source channel onto `Sources`, union a
**clear native-majority Decagon guess** onto `Platform` the same way you union an in-app `app_os` (still
a guess in Slack), and recompute `Distinct retailers`; not found → create with the next `Insight ID`
(`APP-INS-0001`, …, never reused). `Escalated` is set by a human — never by you. Do not write
`App versions` from the Decagon events join.

`Distinct retailers` must move on a found row rather than stay at whatever the row was created with —
a frozen count reads as a problem that spread no further. Set it to **the greater of the stored number
and this week's distinct identifier count** — never their sum, which double-counts a retailer who
reported the same problem in an earlier week, and never a count that includes identifier-less records
(see Retailer identity). The row stores no historical identifiers, so that greater-of rule is the
closest reachable approximation of a true union; `references/notion-schema.md` explains why.

### 8a. Release-boundary check

Because feedback carries `app_version`, you can sometimes tell whether a fix actually shipped — but
only when a ticket anchors the comparison. The Notion schema has no `Fix version` field; don't add
one. Use `Linked ticket` and `App versions`, which already exist:

- No `Linked ticket`, or it isn't closed → skip the release-boundary claim; there's nothing to
  compare against.
- `Linked ticket` is closed → compare this week's `app_version` values against the versions already
  on `App versions`.
  - All new occurrences fall on versions already seen on the row (none newer) → likely stale-build
    reports. Note it; suggest `Fixed` but don't set it.
  - Any occurrence on a version newer than every previously-seen version → not fixed. Say so
    plainly.

Mobile fixes reach users on a release cadence, so an insight keeps accruing occurrences for weeks
after the fix merges. Never read "still recurring" as "still broken" without this check.

### 8b. Spike detection

The 🔺 marker in Step 9 needs a delta and, ideally, a trailing 4-week weekly average. The Notion
schema does **not** store weekly deltas — do not add a new property to hold them.

- **Baseline:** flag an insight as spiking if this week's delta (new occurrences from this run) is
  **≥ 3**.
- **If four weekly deltas can be reconstructed** from timestamps already on the row (e.g. grouping
  `Evidence` entries or occurrence dates into weeks), compute the trailing 4-week average as
  (sum of those four deltas) / 4, and also flag spiking when **delta > 0 and average > 0 and**
  delta ≥ 2× that average. A `delta` of 0 against an average of 0 is not a spike — it's silence, and
  the ratio is undefined besides.
- **If the 4-week average can't be reconstructed**, fall back to the delta ≥ 3 heuristic alone,
  silently — this is expected on most rows (the schema doesn't store weekly deltas) and isn't worth a
  footer clause; see Step 9 "what never appears." Never block the digest on this calculation.

## Step 9 — Compose and post to `#app-cx-feedback`

**Dry-run gate applies here — see Run mode above.** Compose the message, render it; post only on
`run: live`.

### Human-readable, not an audit log

This message goes to people who want to know what's wrong with the app, not how the digest was
produced. Two rules govern everything below:

- **Lead every finding with the plain-English problem, never an ID.** Never put an Insight ID, ticket
  number, or record hash as visible text — write "brand-page tabs never load," not "APP-INS-0001:
  brand-page tabs never load." IDs exist only as a link's destination, never as prose the reader has
  to hold onto. Exception: a Jira/Linear-style ticket number (`FD-356271`) named once in Needs a
  human, since that's how the humans who work those systems already refer to it.
- **One Slack message. No thread by default.** Cut content before splitting into a thread — a thread
  means this rule was violated, not a planned feature of the format.

### What never appears in the post

Real information the run produces, but it's audit detail for whoever maintains the skill, not
customer signal for the channel — capture it in your own reasoning instead of the message:

- which literal MCP tool name resolved for Snowflake/Notion/Slack
- restating every week that Jira/Linear/Embrace/PostHog have no connector — constant, not news (a
  normally-reachable source failing _this_ run is different, see the footer)
- sampling mechanics beyond the one footer count: stratification method, exact prefilter counts,
  `ds` partition lag
- Grain search process when nothing qualified — omit Grain entirely rather than explain an empty search
- full corroboration history — state the fact and link out instead of reconstructing it inline
- self-referential methodology asides ("please sanity-check me," narrating a rule deviation) — if a
  deviation changes a number the reader sees, say so in one clause, not a paragraph

### PII redaction

Notion's `Evidence` property is the only restricted store for a verbatim quote, and only on a live
run. **Redact every quote in everything else a run emits**: the Slack post (live, or the _proposed_
message rendered in a dry run) and the _proposed_ Notion writes rendered in a dry run, their
`Evidence` quotes included — a dry run puts those in a chat transcript rather than in Notion, so the
one sanctioned store never receives them. Redact anywhere a quote appears (new insights, updated
insights, scored items, corroboration): emails, phone numbers, physical addresses, payment last-4s or
full PANs, and obvious person names. Replace each with a bracketed placeholder, e.g.
`[email redacted]`, `[name redacted]`. Redact in place when composing the render — don't stand up a
second database to hold the redacted copy. A live run is unchanged: `Evidence` still gets the true
verbatim quote, and only it does. Source URLs (Decagon, Zendesk, Grain, EVA) are not PII and are not
redacted.

### Source links

Every cited insight links out to its source record — **one link per contributing source**, not just
one link total; an insight seen in in-app feedback, Zendesk and Decagon shows all three. Use exactly
these formats:

| Source                                  | Link                                                                                                                                                                                                                                                                                                                                                                                                                         |
| --------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Decagon                                 | `conversation_url` (already selected in Step 4's query), reliably populated — `https://decagon.ai/admin/conversations#<uuid>`                                                                                                                                                                                                                                                                                                |
| Zendesk (structured mirror and general) | `https://indigofair.zendesk.com/agent/tickets/<id>`, built from the ticket `id`                                                                                                                                                                                                                                                                                                                                              |
| In-app feedback                         | no URL exists — record the row `id` in Notion's `Evidence` for audit, but **the Slack post never shows it**: label the source plainly as `in-app`, no visible id (see Step 9's no-visible-ids rule). A `#retailer-app-feedback` Slack permalink is possible but costs a search per item, so it's best-effort, never required — link the word `in-app` to it when you have one, never print the permalink URL as visible text |
| Grain                                   | the timestamped clip link `grain-research-analyst` returns                                                                                                                                                                                                                                                                                                                                                                   |
| EVA digest corroboration                | Slack permalink to the message in `#evaluate-cx-feedback`                                                                                                                                                                                                                                                                                                                                                                    |

**Never fabricate a link.** If a record has no linkable URL (in-app feedback), label the source `in-app`
with no id, per the row above — never print the row id as a substitute link. If a link can't be
resolved, say so rather than guessing — same standard as the quality bar's "never invent a Notion
link".

**Suggested DRI.** Every New and Updated insight (each one, even several sharing a line) and every
Platform / policy line ends with one mobile-engineer DRI per `references/dri-selection.md`, as inline
code `` `dri: jane.doe` ``. Not the watchlist. Suggest only: never `<@U…>`, `@name` or an email.

In this order. Omit an empty section with one short line rather than padding it. Every bullet below is
one to two lines — if a draft bullet runs longer, cut it, don't wrap it.

1. **Headline** — one line: the single most important thing this run found, usually the biggest spike
   or the strongest cross-pod corroboration. Skip this section entirely if nothing rises above the
   rest of the digest.
2. **New app-experience insights** — every app-experience candidate that clears Step 3's floor is
   classified and canonicalised (Steps 7–8) regardless of which step found it, so this is the full
   list, not just Steps 1–2. One line each: symptom in plain customer language, occurrence count,
   distinct retailers, a link. Add a clause only for real information a reader couldn't infer — a
   gap's known age, a fix in flight, or (for a scored-source item) its **focus area** (e.g. "Vision &
   IA") — not a paragraph, not a wall of quotes. One verbatim quote only when it's the clearest
   evidence. If the only platform on the row is a Decagon session-majority guess, say `guessed iOS`
   (or Android / iPadOS) in that clause — never as if it were an in-app `app_os`. **Sources** line:
   one link per contributing source, labeled by system name, no raw ids.
   **In dry-run**, render the link slot as `(not created — dry-run)`, never a fabricated URL (see the
   quality bar) — an **updated** insight already has a real Notion row and keeps it even in dry-run.
3. **Updated app-experience insights** — delta and new total (`+3 → 36`), 🔺 if spiking per Step 8b,
   same Sources-line and focus-area rule as above. Add the release-boundary read (Step 8a) only when it
   says something — "not yet fixed" or "likely stale-build reports" — skip if there's nothing to
   compare against.
4. **Recurring watchlist** — top 5 app-experience rows by all-time occurrences, one line, no
   elaboration.
5. **Cross-pod corroboration** — only for insights that are new or spiking this run. State the fact
   and link out rather than reconstructing the whole history inline:
   - another pod (e.g. **Evaluate** `#evaluate-cx-feedback`, **Inspire**) tracking the same problem,
     and its status there
   - a **Jira `FD-*`**, **Linear `APP-*`**, **Itekako QA**, **Embrace crash alert**, or **PostHog
     session replay**, best-effort — check whichever connector exists, skip silently if none. Never
     invent a ticket id or link. Link with descriptive text, never the raw id (same no-visible-ids
     rule) — if no URL resolves, cite it in **Needs a human** instead, the one place a bare ticket
     number may appear as visible text.
6. **Platform / policy** — one compact list grouped by the Step 7a table, plain category names, counts
   and suggested owner. No per-item detail. If another pod already tracks it, say so in the same line
   and don't duplicate. Each line gets a mobile-engineer DRI from its top record, whoever owns it.
7. **Needs a human** — only items that need an actual decision from a person. One line each: the
   ambiguity and the decision needed. Cut anything that's just process narration about how the run was
   produced.
8. **Footer**, one italic line:
   `Last 7d · N native records (N iOS · N Android · N iPadOS, N Decagon guessed) · N app-experience (N
insights) · N platform/policy · N new · N updated · Decagon N/~N sampled · Zendesk N/~N sampled ·
run: dry-run` (or `run: live`). Native records are in-app + Zendesk structured **plus** Decagon rows
   whose session-majority guess is a single native OS; the `N Decagon guessed` clause is required so
   those are never read as in-app-grade `app_os`. Both sampling clauses are **required every run** —
   Steps 4/5 always cap a much larger pool, and a capped sweep must never read as full coverage. `run:`
   reflects what happened, not just the trigger: a live run that couldn't post to Slack says `dry-run`
   here too (see `references/tool-resolution.md`). If Snowflake, Notion, Slack, or Grain was unreachable
   _this run_, add one clause naming it — a real gap in this week's data. The best-effort corroboration
   connectors (Jira/Linear/Itekako/Embrace/PostHog) never get this clause (missing and down look the
   same). Any DRI from the pod-lead last resort adds `DRIs: on-call unreadable, pod-lead fallback`.

## Known gaps

See `references/known-gaps.md` (app store reviews are not ingested; Salesforce Product Feedback is
brand-voice, not retailer-voice).

## Quality bar

- **Quote customers verbatim in Notion.** Never smooth a quote into cleaner prose. Redact PII from
  everything else the run emits — the Slack post, and a dry run's rendered Notion writes; see Step 9's
  PII redaction rule. Only a live `Evidence` write gets the raw quote.
- **Never invent an occurrence count, a Notion link, a source link, an insight id, a relevance
  score, or a DRI.**
- **Always disclose sampling at the level a reader needs.** If a source was capped, say so — but the
  exact stratification method and prefilter counts are audit detail, not for the post; see Step 9's
  "what never appears" list.
- **Never pad to reach N.** Zero relevant items from the scored sources is a fine result.
- **Score every candidate against the Step 3 rubric internally**, but don't print the `score/8` in the
  post — see Step 9's render rules. The score decides what makes the cut; it isn't itself customer
  signal.
- **Report the split honestly.** A week that is mostly platform/policy is a real finding, not a
  failure to filter.
- **A partial digest that names the source it couldn't reach beats a complete-looking one that
  silently dropped it.**
- **Do not open Jira/Linear tickets, escalate, set `Escalated`, or tag a DRI.** Let a human decide.

## Required data access

Resolve Snowflake, Notion, Slack, and Grain tools at runtime per `references/tool-resolution.md`.
Jira/Linear/Itekako/Embrace/PostHog connectors are best-effort; skip silently if absent.

MCP tool names differ per host. **Resolve the query tool at runtime with the fallback chain** — never
hardcode a tool name. Unreachable-source handling: `references/tool-resolution.md`.

## Reference files

Read these as needed instead of duplicating them here:

- `references/queries.md` — the SQL for Steps 1, 2, 4, 4b and 5.
- `references/source-gotchas.md` — the `ds` snapshot and Zendesk-keyword gotchas, plus why Decagon
  `user_device` is unusable and how the 30-minute session-majority guess is allowed.
- `references/notion-schema.md` — the full Step 8 property table, fixed select options, and
  found/not-found write rules.
- `references/known-gaps.md` — why app store reviews and Salesforce aren't sources here.
- `references/tool-resolution.md` — the runtime MCP tool-resolution fallback chain.
- `references/dri-selection.md` — the suggested-DRI procedure, reusable by a ticket filer.

## Related skills

`grain-research-analyst` (Step 6), `analyze-decagon-conversations`, `eppo-xp-slack-digest` (Slack
formatting).

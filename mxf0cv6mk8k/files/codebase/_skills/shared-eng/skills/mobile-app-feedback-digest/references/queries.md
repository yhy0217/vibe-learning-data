# Source queries

The SQL behind Steps 1, 2, 4, 4b and 5 of `SKILL.md`. Run these against Snowflake per the tool
fallback chain in `SKILL.md`'s Required data access section. Apply the Retailer identity policy
(`SKILL.md`) to every identifier column below.

## Step 1 — In-app feedback (always include)

```sql
select id, created_at, user_id, app_os, app_version, feedback_type, details
from analytics.production.mobile_app_feedbacks
where app_identifier = 'com.faire.retailer'
  and app_os in ('iOS', 'Android', 'iPadOS')
  and created_at >= dateadd('day', -7, current_timestamp())
order by created_at desc
```

`feedback_type` is `GIVE_FEEDBACK`, `REPORT_BUG`, or `REQUEST_FEATURE`. Expect ~20–30 records (a
representative week: 12 iOS, 8 Android, 1 iPadOS). Under 10 or over 60 warrants a line in **Needs a
human** — usually a pipeline problem, not a shift in sentiment.

No URL exists for this source — `id` is the only citable handle for Source links (SKILL.md Step 9).

## Step 2 — Zendesk structured mobile mirror (always include)

```sql
-- Resolve the snapshot cheaply first, then substitute the literal below.
select max(ds) as latest_ds from analytics.cx.tickets;
```

```sql
select id, created_at, subject, contents, topic, source,
       'https://indigofair.zendesk.com/agent/tickets/' || cast(id as varchar) as ticket_url,
       regexp_substr(contents, 'App:\\s*([^\\s]+)',     1, 1, 'e', 1) as app_identifier,
       regexp_substr(contents, 'OS:\\s*([^\\s]+)',      1, 1, 'e', 1) as app_os,
       regexp_substr(contents, 'Version:\\s*([^\\s]+)', 1, 1, 'e', 1) as app_version,
       regexp_substr(contents, 'User:\\s*([^\\s]+)',    1, 1, 'e', 1) as user_token
from analytics.cx.tickets
where ds = '<latest_ds>'
  and created_at >= dateadd('day', -7, current_timestamp())
  and contents ilike '%Mobile app bug report%'
```

Keep rows whose parsed `app_os` is native **and** `app_identifier = 'com.faire.retailer'`. Dedup
against Step 1 on **retailer identity and problem together**: a row is the same occurrence as a
Step 1 record only when its `user_token` matches that record's `user_id` **and** the two describe
the same underlying problem. Otherwise — no matching `user_token`, or a matching retailer with a
different problem — it's a distinct occurrence, not a duplicate to discard.

`analytics.cx.tickets` has no URL column, so `ticket_url` is constructed from `id` — the link to
emit for Source links (SKILL.md Step 9), matching the construction already used in production
`Faire/datascience` SQL (`scripts/ads/sql/ads_keyword_matched_product_feedback*.sql`).

## Step 4 — Decagon retailer conversations (scored)

```sql
select conversation_id, created_at, summary, customer_feedback, csat, undeflected, conversation_url,
       coalesce(nullif(replace(metadata:retailer_token::string, '"', ''), ''), user_id::string)
         as retailer_identifier,
       metadata:primary_contact_reason_tag::string as reason_tag,
       metadata:sentiment::string as sentiment
from analytics.decagon.conversation
where created_at >= dateadd('day', -7, current_timestamp())
  and (metadata:user_type::string = 'retailer' or tags[0]:name::string = 'Retailer')
  and (summary ilike any ('%app%', '%phone%', '%scan%', '%push notification%', '%tablet%',
                           '%crash%', '%freeze%', '%frozen%', '%jank%', '%hang%', '%login%',
                           '%checkout%', '%cart%')
       or customer_feedback ilike any ('%app%', '%phone%', '%scan%', '%crash%', '%freeze%',
                                        '%frozen%', '%jank%', '%hang%', '%login%', '%checkout%',
                                        '%cart%'))
order by created_at desc
limit 300
```

**Retailer filter:** `TAGS[0]:name = 'Retailer'` is the documented column (see
`analyze-decagon-conversations`); `metadata:retailer_token` is confirmed in `Faire/datascience`
production SQL (`scripts/ads/sql/ads_keyword_matched_product_feedback_enriched.sql`) as a real field
on this table. `metadata:user_type` was not independently confirmed there, but Snowflake's `:`
accessor returns null for missing keys rather than erroring, so the `or` is safe regardless of
whether the field exists on a given row. Don't add a column neither side confirms.

**Prefilter phrasing:** the extra terms (crash/freeze/frozen/jank/hang/login/checkout/cart) widen what
gets _scored_, not what gets _included_ — Step 3's floor still applies, so a hit on "cart" alone won't
clear it without real app-specificity and evidence strength.

~15,700 retailer conversations/week, so prefilter before scoring. **State the cap in the footer** —
"Decagon: 300 of ~15,700 sampled" — so a truncated sweep never reads as full coverage.

`retailer_identifier` falls back to the row-level `user_id` when `metadata:retailer_token` is absent
(it isn't always populated). Apply the Retailer identity policy in `SKILL.md` — a row with neither is
still an occurrence, just not a distinct retailer.

`summary` is Decagon's own summary, so evidence strength rarely exceeds `1`; that's correct, and it's
why Decagon items seldom clear the floor. When one does, it's usually a native-feature complaint.
`undeflected`, `csat` and `reason_tag` are useful for sizing an insight's support cost.

`conversation_url` is the link to emit for Source links (SKILL.md Step 9) — reliably populated
across this query's results.

### Step 4b — 30-minute session-majority platform guess (required, not a filter)

Do **not** filter the Step 4 result set with this join. Run it against the **sampled**
`conversation_id`s (or wrap Step 4 as the `sampled` CTE below) so `analytics.canonical.events` is
scanned only for those retailers. `kinesis.events` also has `retailer_token` + `app_os`, but it is
too large for a 7-day unfiltered scan — do not substitute it.

`app_os` on native events is mixed-case (`iOS`/`ios`); normalize before counting. `web-retailer`
often has `app_os` null — treat the identifier, not `app_os`, as web.

```sql
with sampled as (
  -- Prefer: the 300 rows already returned by Step 4, re-selected by conversation_id.
  -- One-shot alternative: paste the Step 4 SELECT as a subquery here, including
  -- nullif(replace(metadata:retailer_token::string, '"', ''), '') as retailer_token.
  select conversation_id, created_at,
         nullif(replace(metadata:retailer_token::string, '"', ''), '') as retailer_token
  from analytics.decagon.conversation
  where conversation_id in (<conversation_ids from Step 4>)
),
sessions as (
  select
    s.conversation_id,
    case
      when e.app_identifier = 'web-retailer' then 'web'
      when lower(e.app_os) = 'ios' then 'iOS'
      when lower(e.app_os) = 'android' then 'Android'
      when lower(e.app_os) = 'ipados' then 'iPadOS'
    end as platform,
    e.user_session_id
  from sampled s
  join analytics.production.retailers r
    on r.token = s.retailer_token
  join analytics.canonical.events e
    on e.user_retailer_id = r.id
   and e.created_at >= dateadd('minute', -30, s.created_at)
   and e.created_at < s.created_at
   and e.app_identifier in ('com.faire.retailer', 'web-retailer')
  where s.retailer_token is not null
),
by_platform as (
  select conversation_id, platform, count(distinct user_session_id) as sessions
  from sessions
  where platform is not null
  group by 1, 2
),
rolled as (
  select
    conversation_id,
    sum(iff(platform = 'web', sessions, 0)) as web_sessions,
    sum(iff(platform <> 'web', sessions, 0)) as native_sessions
  from by_platform
  group by 1
),
top_native as (
  select
    conversation_id,
    max(platform) as guessed_platform,
    max(sessions) as top_native_sessions,
    count(*) as n_tied
  from (
    select
      conversation_id,
      platform,
      sessions,
      rank() over (partition by conversation_id order by sessions desc) as rnk
    from by_platform
    where platform <> 'web'
  )
  where rnk = 1
  group by conversation_id
)
select
  s.conversation_id,
  r.native_sessions,
  r.web_sessions,
  iff(r.native_sessions > coalesce(r.web_sessions, 0)
      and t.n_tied = 1
      and t.top_native_sessions > r.native_sessions / 2,
      t.guessed_platform,
      null) as guessed_platform
from sampled s
left join rolled r on r.conversation_id = s.conversation_id
left join top_native t on t.conversation_id = s.conversation_id
```

**How to apply `guessed_platform`:**

- `iOS` / `Android` / `iPadOS` — native sessions strictly outnumber web, that OS is the unique top,
  **and** it has more than half of native sessions. Fill Notion `Platform`, count the row in footer
  native totals, and say `guessed iOS` (etc.) in Slack when this is the only platform evidence.
- `null` — no token, no session in `[created_at - 30m, created_at)`, web-primary, native-vs-web tie,
  two native OSes tied, or the top OS is not a native-session majority. Leave `Platform` blank.
  Still score the conversation.
- Never raise or lower a Step 3 score because of this column. Never write `App versions` from it.

Measured on 120 keyword-prefiltered retailer conversations (2-day window). Last session median is
~0 minutes before `created_at` (p90 ~2m) — the report is almost always fired during or right after
the session. A 30-minute window covers that without pulling in earlier web browsing: ~95% have a
session in the window; ~22% native-majority (~100% native session share when tagged); ~47%
web-primary; ~27% tied/mixed. The same sample under 24h tagged only ~10% native — extra web sessions
flipped the majority. 15m matched 30m on native yield; 60m+ started losing natives to web. 24h and
30m never disagreed on OS when both tagged; 15 of 26 thirty-minute natives were invisible at 24h.

## Step 5 — General Zendesk (scored, with negative filters)

```sql
select id, created_at, subject, contents, topic, retailer_id,
       'https://indigofair.zendesk.com/agent/tickets/' || cast(id as varchar) as ticket_url
from analytics.cx.tickets
where ds = '<latest_ds>'
  and created_at >= dateadd('day', -7, current_timestamp())
  and contacting_entity = 'retailer'
  and is_internal_requester = false
  and (contents ilike any ('%in the app%', '%the app keeps%', '%app crash%', '%app won''t%',
                           '%scanner%', '%barcode%', '%push notification%'))
  and contents not ilike '%sent from my iphone%'
  and contents not ilike '%sent from my ipad%'
  and contents not ilike '%sent from outlook for android%'
  and contents not ilike '%yahoo mail for iphone%'
  and contents not ilike '%application%'
order by created_at desc
limit 300
```

Also state this cap in the footer. `retailer_id` is nullable on some tickets (chat/email intake
without an identified account) — apply the Retailer identity policy in `SKILL.md` rather than
dropping the row. `ticket_url` is the link to emit for Source links (SKILL.md Step 9), the same
construction as Step 2.

See `references/source-gotchas.md` for the `ds` snapshot and Zendesk-keyword gotchas before touching
this query.

# Staging queries for one container

Open this file when scoping check SQL to a container, not when deriving
names from protos. Client event slots and id names:
`../enable-impression-logging/references/event-fields.md`.

"Scope a check" here means: copy the production check query as written,
keep its `FAILURE_REASON` CASE and table names, and add `WHERE` filters
for this container, this window, and (for client tables) `app_os`, so it
runs on one container's traffic instead of all of production. It is a
filtered copy, not a rewrite.

The production contract is the check SQL in `Faire/datascience` under
`airflow/dags/sql_validation/definitions/discovery_product_platform/`.
This skill runs those same predicates, scoped to this container, against
events from staging testing (still `ANALYTICS.KINESIS`; client tile events
on the container alone, never on surface, so a wrong surface still shows
up; see Filters).
Do not invent a second schema. Human walkthrough:
[Product Impression Validators Runbook](https://www.notion.so/faire/Logging-Event-Validators-Runbook-1dd2efb5c25a8015857acc15d1d094fc).

**Not settled before launch.** These production gates are not conclusive
on staging-test traffic. Do not treat them as passed on this run:

- **Legacy-versus-new parity files** (`catch_all_legacy_match_revamp_*`).
  Do not run them; a day times out the Snowflake MCP. The presence-count
  comparison is not those files (Legacy versus new below).
- **Backend matching** when the matching-lookback backend count is 0.
  Skip the matching files (Skip joins when backend is empty). Impersonated
  sessions are not in backend tables; a non-impersonated session can still
  match.
- **Production monitor unmutes.** Keep a matching-file exclusion while
  the surface is unlaunched: impersonated staging traffic would page it.

Need the check SQL itself, not a paraphrase of it. Use a sibling
`datascience` checkout when there is one. Without one, read the same
file from GitHub:

```bash
gh api -H 'Accept: application/vnd.github.raw' \
  '/repos/Faire/datascience/contents/airflow/dags/sql_validation/definitions/discovery_product_platform/<family>/sql/<file>.sql'
```

`<family>` is `product`, `brand`, or `surface`, matching the folder the file
is listed under in Which checks below. A dedicated monitor named in a
catch-all exclusion lives elsewhere under `sql_validation/definitions/`
(for example `evaluate/brand_page/sql/`). Take its folder from the
exclusion comment, or find it once with
`gh api '/search/code?q=repo:Faire/datascience+filename:<file>.sql'`, then
fetch it with the same contents call. If it cannot be found, put that
check on the "Not checked" line; never treat it as passed.

Either way, open each `.sql` file in its own call (independent files can
be fetched in parallel); copy `FAILURE_REASON` and column references from
it. Do not load the whole directory into context. A missing checkout is not a reason to stop; a missing
Snowflake MCP is.

## Snowflake source of truth

Do not search for a staging database or schema. The checked-in validators
currently name the staging-observed streams with fully qualified
`ANALYTICS.KINESIS` relations:

- `ANALYTICS.KINESIS.IMPRESSION_REQUESTS`
- `ANALYTICS.KINESIS.PRODUCT_IMPRESSIONS`
- `ANALYTICS.KINESIS.BRAND_IMPRESSIONS`
- `ANALYTICS.KINESIS.VIEWPORT_IMPRESSIONS`
- `ANALYTICS.KINESIS.EVENTS`

Use only the relations referenced by the assigned validator file and preserve
their names verbatim. Staging is the environment whose traffic produced the
events, not `ANALYTICS.STAGING`. Do not run `SHOW DATABASES`, `SHOW SCHEMAS`,
or broad `INFORMATION_SCHEMA` searches. Relation discovery is allowed only
when the fetched validator names a different table or its exact fully
qualified relation returns "does not exist".

No session preflight: do not run `SELECT CURRENT_ROLE()` or
`CURRENT_WAREHOUSE()`, and do not run a query just to compute the window.
All relations are fully qualified, so database and schema do not matter.
Write the window inline as a closed range, for example
`created_at >= DATEADD(day, -1, CURRENT_TIMESTAMP()) AND created_at < CURRENT_TIMESTAMP()`
for presence. Matching windows end one hour ago instead (see below).

## Discover the container pair

Before the confirmation form or validation checks, run a cheap one-hour
lookup in `ANALYTICS.KINESIS.VIEWPORT_IMPRESSIONS`. Check the supplied value
against both event families:

- Typed: path `product_tile-client_product_impression_enter-view` (brand:
  `brand_tile-client_brand_impression_enter-view`), with the exact nested
  value
  `TRY_PARSE_JSON(PARAMETERS[1]):product_container_definition:product_surface_container`
  (brand: `brand_container_definition:brand_surface_container`). A
  top-level `product_surface_container` / `brand_surface_container` on
  that JSON is usually null; do not parse it first and retry. `CONTAINS`
  on `'"product_surface_container":"<CONTAINER>"'` (brand:
  `'"brand_surface_container":"<CONTAINER>"'`) is still the cheap
  presence filter when the nested field is populated.
- Legacy: `product_tile-tile-view`. Do not equality-filter
  `PARAMETERS[8]` (`containerContext`) on the typed proto name; SDUI and
  native often emit a different string. Once typed rows exist, join those
  data fetch ids (request ids) to legacy views and read `PARAMETERS[8]`
  from the join. Equality on `PARAMETERS[8]` is only for a supplied value
  that already looks like an emitted legacy string. Do not treat piped
  `Context` (`PARAMETERS[0]`) as the Phase 2 container.

Treat a legacy value as an opaque emitted string. SDUI commonly emits
`<PROTO>|<HARD-CODED-STRING>`; the hard-coded part does not need to be a
member of a proto, and the full value does not need to equal the typed
container.

Once either family has rows, collect its non-empty data fetch ids (request
ids) and find the other family on those same ids. Legacy tile views use
`PARAMETERS[1]::STRING` (`RequestId`); typed enters use
`TRY_PARSE_JSON(PARAMETERS[1]):data_fetch_id[0]::STRING`. Return only the
distinct typed-container / legacy-container pairs with counts, not event
rows. Start from the events that exactly match the supplied value, then join
the opposite family by data fetch id (request id) and group by both emitted
container values. If several opposite values share those ids, put the
majority on **Legacy container** and the rest on **Also paired** in the
confirmation form. Do not paste fetch-id counts into that form.

Use the mapped typed value for surface and variant proto lookup. Proto
equality is only a fallback when the one-hour window has no usable data
fetch id (request id). If the hour is empty, widen this discovery to one
day, then use the normal three-day and seven-day presence widening below.
Do not require a legacy proto match when an emitted data-fetch-id pair
identifies the legacy value.

For the rest of this document, `<CONTAINER>` means the resolved typed
container and `<LEGACY_CONTAINER>` means its mapped emitted legacy value.
They may be different strings.

## Cost

These streams are large. A wide scan times out the Snowflake MCP (~60s)
and burns warehouse time; dumping rows or full `.sql` files burns tokens.

**Presence and volume first.** After context discovery and confirmation,
before any catch-all file, run the one-day count queries below together.

Client probes here are new enters, new clicks when counted, and (for
products) legacy tile views. Surface views do not count: they have no
container, so a live surface shows traffic even when this container has
none. A probe that was not run does not block widening. A single platform
with no rows is not a reason to widen.

Widen each side on its own, 1 day → 3 days → 7 days, then stop:

- If every client probe that ran is 0, rerun the client probes wider,
  whatever backend shows.
- If backend is 0, rerun it wider.
- Never start unbounded, and never JSON-parse a multi-day scan.
- The window is empty only when both sides are still 0 at seven days;
  then say so and stop.

After a widen, pick the later-window anchor:

- Any client probe returned rows: take `MAX(created_at)` across every
  client probe that returned rows, not one probe. Every later window uses
  that timestamp instead of now: "last day" and "last hour" below end
  there; matching still ends one hour before it. Examples below are
  written against `CURRENT_TIMESTAMP()`; swap in that `MAX`, including in
  the `IMPRESSION_REQUESTS` snippet.
- Every client probe still 0 at seven days, and backend has rows: that
  `MAX` is NULL. Do not write `created_at < NULL`. Report a client logging
  gap (client empty, backend not) and keep later windows relative to
  `CURRENT_TIMESTAMP()`, including matching ending one hour ago. If
  backend is also 0, the window is empty (see above): stop; do not call
  that a client logging gap.

Say in the report which window was checked.

1. Backend, grouped by `path`, selecting `COUNT(*)` and
   `COUNT(DISTINCT request_id)` (the report's request total). Matching
   paths are a separate lookback count (Skip joins below), not this
   one-day probe. Product uses `PRODUCT_IMPRESSIONS`
   with `product_surface_container = '<CONTAINER>'`. Do not filter on
   `container_name`: that is the legacy column, often null on new backend
   rows. The data-fetch-id (request-id) mapping already resolved the separate legacy emitted
   value. Brand uses
   `BRAND_IMPRESSIONS` with `brand_surface_container = '<CONTAINER>'`;
   that table has no `container_name`. No `ILIKE`. Never count
   `IMPRESSION_REQUESTS` by a guessed path: its request total comes from
   `COUNT(DISTINCT request_id)` on these impression rows.
2. Client tile enters and leaves, grouped by path, platform, and
   `PARAMETERS[0]` (the surface token): `VIEWPORT_IMPRESSIONS` with
   `path IN ('product_tile-client_product_impression_enter-view',
'product_tile-client_product_impression_leave-view')` (brand:
   `brand_tile-client_brand_impression_enter-view` and
   `brand_tile-client_brand_impression_leave-view`) and
   `CONTAINS(PARAMETERS[1]::STRING, '"product_surface_container":"<CONTAINER>"')`
   (brand: `brand_surface_container`). Use `CONTAINS`, not `LIKE`: in `LIKE`
   every `_` in the container name is a single-character wildcard. Do not
   filter on surface (`PARAMETERS[0]`): a predicate on `<SURFACE>` would
   hide tiles logged under the wrong surface. `SELECT` path, platform,
   `PARAMETERS[0]`, and `COUNT(*)`. Group by all three so a wrong surface is
   its own row, not mixed into `<SURFACE>`'s count. One container has one surface (`<SURFACE>` from
   proto). Any other token is ❌ on that platform (owner: that client),
   not another surface to check. Several platforms with the same surface
   are expected. A product container missing from the new enum is a gap
   to report, not a reason to query `container_name` or to rebind this
   probe to legacy tile views (that would duplicate probe 5). Enters fill
   the volume table; leaves are the new-side count for legacy-versus-new
   below. Do not add a second scan for leaves.
3. Surface views, grouped by platform: `EVENTS` with
   `event_key = 'products_platform-surface_page_enter_view-action_category_pageload'`
   and `PARAMETERS[0]::STRING = '<SURFACE>'`. Filter on the agreed surface only;
   extra tokens from probe 2 are errors, not extra surfaces to count.
   This probe does not wait on 2.
4. New clicks, grouped by platform: `EVENTS` with `event_key IN
('product_tile-product_click-click', 'product_tile-product_quick_add-click',
'product_tile-product_brand-click', 'product_tile-product_save_to_board-click')`,
   and the same `PARAMETERS[1]` container `CONTAINS` as the enters, with no
   surface filter. For a brand container, use the brand click event keys
   listed in `catch_all_brand_events_have_required_fields.sql` with the
   `brand_surface_container` `CONTAINS`; if that file lists none, omit the
   clicks row rather than reporting zeros.

Group every client count, here and in every client-side check file, by
`LOWER(COALESCE(NULLIF(app_os, ''), 'web'))`: new web events log
`app_os = 'web'`, legacy web events leave it empty, and legacy app events
log `Android` and `iOS` in mixed case. This applies to probe 5 too.

5. Legacy tile views, grouped by platform and `PARAMETERS[7]` (the
   legacy surface token): `VIEWPORT_IMPRESSIONS` with
   `path = 'product_tile-tile-view'` and
   `PARAMETERS[8]::STRING = '<LEGACY_CONTAINER>'`. That slot is
   `containerContext` (event-fields.md). `PARAMETERS[0]` is piped
   `Context`, not the Phase 2 container. Do not filter on the legacy surface
   (`PARAMETERS[7]`): a wrong token must still count. `SELECT` platform,
   `PARAMETERS[7]`, and `COUNT(*)`. Group by both; any
   value other than `<SURFACE>` is the same ❌ as probe 2.

Legacy clicks (`EVENTS`, keys such as `product_tile-product-click`) use
the click slots in event-fields.md. Filter `containerContext` on
`<LEGACY_CONTAINER>`; do not treat the surface slot as the container. Leave
them out of this presence list: the legacy-versus-new count comparison
below uses tile views and new leaves, not clicks (click parity stays with
the production check this skill does not run).

Always run 5 for product containers when context discovery found a legacy
value, even when that full value is in neither legacy enum. Tile-view
`containerContext` may be a layout slug or a `ProductTileScreenContainer`
member (event-fields.md). "No legacy events" comes from this count being
0 on every platform, never from the proto alone. If discovery found no
legacy counterpart, report that gap and do not invent a legacy filter.
Brand containers have no legacy enum.

6. Empty container definition, last hour ending one hour ago (same lag
   as matching), grouped by platform. Typed enters on `<SURFACE>`
   (`PARAMETERS[0]` = `<SURFACE>`, path
   `product_tile-client_product_impression_enter-view`, brand:
   `brand_tile-client_brand_impression_enter-view`) whose
   `TRY_PARSE_JSON(PARAMETERS[1]):product_container_definition:product_surface_container`
   (brand:
   `TRY_PARSE_JSON(PARAMETERS[1]):brand_container_definition:brand_surface_container`)
   is null or `''` (including `"product_container_definition":{}` /
   `"brand_container_definition":{}`). Parse `PARAMETERS[1]`, then the
   nested key — not `TRY_PARSE_JSON` of the enum string. A `CONTAINS`
   filter drops these rows, so the scoped revamp required-fields
   catch-all will not report them.

   Attribute with `EXISTS`, never an inner join. Client
   `data_fetch_id[0]` → `PRODUCT_IMPRESSIONS.request_id` (brand:
   `BRAND_IMPRESSIONS.request_id`). Matched row: `impression_id` =
   `data_fetch_candidate_id` when present. Column:
   `product_surface_container` / `brand_surface_container`.
   - This-container required-field miss: candidate present and that
     column equals `<CONTAINER>` (owner: that client; Suggested fix:
     Client event missing a required field, or SDUI container
     definition arrives null).
   - Sibling ⚠️: candidate present and that column is some other
     non-empty value.
   - Unattributed ⚠️: everything else. One Issues line for `<SURFACE>`.

   Do not skip this probe because probe 2 already counted CONTAINS
   matches.

Do not `TRY_PARSE_JSON` / `PARSE_JSON` on probes 1–5. Probe 6 parses
`PARAMETERS[1]` the same way discovery does.

**Legacy versus new, from the counts** (product containers only).

Production checks legacy-vs-new parity with
`catch_all_legacy_match_revamp_viewport_impressions.sql` and
`catch_all_legacy_match_revamp_product_events.sql` (brand:
`catch_all_legacy_match_revamp_brand_events.sql`). Do not run them here:
a day of any of them times out the Snowflake MCP.

Instead, compare two counts you already have: legacy tile views (5) and
new tile **leaves** from probe 2, per platform, using the production
thresholds and the production denominator. Production's
`catch_all_legacy_match_revamp_viewport_impressions.sql` pairs
`product_tile-tile-view` with `product_tile-client_product_impression_leave-view`,
not with enters. This is a quick check that both streams are logging, not
the production parity check. Those daily files stay the gate after launch,
so the report never says parity passed.

Web often logs fewer leaves than enters (missing exits). That gap is
accepted: do not raise it as a dual-logging issue, and do not compare
legacy views to enters on web or it will look like a ~10% miss when
leaves and legacy actually match.

Brand containers get no count comparison here: put "brand legacy
parity" on the report's "Not checked" line.

Compare legacy tile views (5) with new tile leaves (2) per platform:

- ❌ one stream has rows on a platform where the other has none, after
  filtering each family on the request-id-mapped typed or legacy value: a
  real gap;
- if request-id discovery found several plausible counterpart values, run
  the surface check below before raising anything, since the tiles may be
  labelled with another container there;
- ✅ within the production thresholds, where the gap is
  `|legacy − leaves| / (legacy + leaves)`: at most 5% when the combined
  count is over 1,000, at most 10% for 200 to 1,000. Do not divide by
  the larger of the two: that turns a ~5% combined gap into ~10% and
  false-flags web;
- otherwise, check the surface before raising anything. Legacy and new
  events sometimes label the same tile with different container names,
  and production compares per surface for that reason. On the last hour, for that platform, count legacy tile
  views by `PARAMETERS[7]` and new tile **leaves** by `PARAMETERS[0]` for
  `<SURFACE>`, across every container on that surface: no container
  filter on either side, or the comparison repeats the labelling split. Raise ⚠️ only if these surface totals are also
  outside the thresholds; otherwise ✅, with the labelling difference as a
  note in the table.

**Skip joins when backend is empty.** Decide on the backend count over
the matching lookback (the same `COUNT(*) GROUP BY path` that gives the
matching paths below), not the one-day presence count: cached layouts can
point at yesterday's requests. If that count is 0, run none of the matching
files: `missing_matching_request_*`, `missing_brand_matching_request_events.sql`,
and the backend-impression matching files. Put matching on the report's
"Not checked" line. Do not raise a backend-owner issue: impersonated
staging sessions are not in those tables, which is the usual pre-launch
case. A non-impersonated session can still match when backend rows exist.

**Filters.** Put a closed `created_at` (or the file's timestamp column)
range in the `WHERE` before any join, JSON parse, or `FAILURE_REASON`
CASE. Do not `OR created_at IS NULL` on these streams; that disables
pruning. Filter on the exact full container name (equality, or the exact JSON
key and value), never a prefix, which matches sibling containers; never
`ILIKE '%token%'`. On JSON container predicates use `CONTAINS`, never
`LIKE` (`_` is a single-character wildcard and matches sibling
containers). Add `path` or event key, then container, then `app_os`
when known. No surface filter on client tile events: filtering on
`<SURFACE>` would hide a wrong-surface error. Flag any other surface as
❌; do not add it to the filter. Only surface-view files filter on
surface (the agreed `<SURFACE>`). Parse revamp JSON only after `event_key` and
`created_at` already restrict the scan.

**Shape.** `COUNT(*)` grouped by `FAILURE_REASON`, plus platform and
surface for client tables and `path` for backend impression tables and
`IMPRESSION_REQUESTS`, so thresholds can apply per slice. No `SELECT *`,
no event dumps. If a check fails and you need
an example, `LIMIT 20` on the failing slice only.

**Order and parallelism.** One check per MCP call, but issue every check
that does not depend on another's result in the same turn, as parallel
calls. Only these dependencies force a wait:

1. **Presence and volume.** Run the count queries above together,
   including surface views (3) on `<SURFACE>`.
2. **Everything else**, once they are back: required-fields, surface-view
   required fields (only if surface views are present), valid surfaces
   (always), and matching joins (only if the matching-lookback backend
   count was non-zero). None of these depend on each other:
   fetch their check files and run them together.

**Heavy checks start on one hour.** These parse JSON across a full
`VIEWPORT_IMPRESSIONS` or `EVENTS` scan, so filter them to the last hour from
the start (a day times out the MCP): `catch_all_bookend_events_has_required_fields.sql`,
`catch_all_revamp_product_events_have_required_fields.sql`,
`catch_all_brand_bookend_events_has_required_fields.sql`,
`catch_all_brand_events_have_required_fields.sql`, both surface-view files
(scoped as Which checks describes), and the `IMPRESSION_REQUESTS` check
below (which uses the hour ending one hour ago instead, as shown there). Say in the report which window each covered. For a high-volume
container (over 2M new tile enters in the day), run the bookend and
new-event required-field files on the last 15 minutes instead; that is
still hundreds of thousands of events. If a 15-minute check times out, its
one retry is the last 5 minutes, never the hour.

Presence, volume, and backend required fields stay on the last day, except
the `IMPRESSION_REQUESTS` check (see Scope and run for its window).
Tile-to-request matching also covers one day, but the day ending one hour
ago (25 hours ago to 1 hour ago), like every matching window. Click-to-request matching (`missing_matching_request_events.sql`,
and the brand request file) and matching against backend impressions run
their client side on the hour ending one hour ago.

For any matching against `IMPRESSION_REQUESTS`, collect this container's
client data fetch ids (request ids) first, then look up only those: a CTE of
`SELECT DISTINCT request_id` from the client events, joined to
`IMPRESSION_REQUESTS` over the matching lookback. Joining against every
request id in that lookback times out.

Do not issue `SELECT LAST_QUERY_ID()` as a second MCP call; this Snowflake
MCP does not share a session, so the id is null. If the tool result has no
query id, record that and move on.

A timeout is not a pass, and repeating the same query will time out again.
On a timeout: do not retry it unchanged. Run it once more on a narrower
window with the same predicates: the last hour for a check that started on
a day, the last 15 minutes for one that started on an hour, the last 5
minutes for one that started on 15 minutes. A retry keeps the original
end: matching checks still end one hour ago (the hour ending one hour ago
narrows to the 15 minutes ending one hour ago) and keep the full backend
lookback, or backend lag brings back false unmatched rates. If that fails too, record the check as not
checked and move on. A check that did not finish is not a logging issue:
it goes on the report's "Not checked" line with the dashboard to verify it,
never into Issues with a suggested fix. Once a narrower window succeeds, do
not re-run the wider one. A dropped connection (not a timeout) may be
retried once unchanged. Never dump rows.

**Matching against backend impressions.** Product:
`catch_all_viewport_impressions_match_product_impressions.sql`. Brand:
`missing_brand_matching_impression_events.sql`, same scoping.

The file as written joins against every backend impression over three
days, which times out. Scope it this way instead:

- Keep the file's client-side filters and its backend lookback (two days
  before the client window to one day after, as below).
- Run the client side on the hour ending one hour ago.
- Filter the backend side by this container's matching-lookback paths,
  not by its container column. Backend impressions can leave
  `product_surface_container` empty, and a container filter would report
  those tiles as unmatched. Put the paths in one backend-side `OR` (for
  example `path = '/api/v3/layout/brand-page-filtered-components' OR path
LIKE '/api/search/maker-products/%'`).
- Do not slice unmatched client rows by `path`: they have no joined
  backend impression.

Path list:

- Use the list the parent passed from the matching-lookback count.
- If none was passed (the parent is scoping this file itself), run the
  same cheap `COUNT(*) GROUP BY path` as presence probe 1, over the
  matching lookback, with that probe's container filter
  (`product_surface_container` or `brand_surface_container`; never
  `container_name`). If that count is 0, skip this matching file (`Skip
joins when backend is empty`).
- Do not reuse the one-day presence paths: a cached layout can come from
  a path that had no traffic in the last day.
- `needs_parent` is only the runner status for "Snowflake was unavailable
  in the child". It is not this missing-path-list case.

## Which checks

Take product vs brand from which container proto holds the value. Do not
ask.

Product (`…/product/sql/`):

- `catch_all_impression_requests_has_required_fields.sql`
- `catch_all_product_impressions_has_required_fields.sql`
- `catch_all_legacy_viewport_impressions_has_required_fields.sql`
- `catch_all_legacy_product_events_have_required_fields.sql` (scope
  click keys on `PARAMETERS[6]` = `<LEGACY_CONTAINER>`; the file's
  `screen_context` CASE is the surface slot, `[5]` for clicks, `[6]` for
  submits, `[7]` for tile views. Submit keys in that file have no
  container slot: filter those on the agreed surface only and report
  failures as ⚠️ for the surface owner, like surface-view required
  fields)
- `catch_all_revamp_product_events_have_required_fields.sql`
- `catch_all_bookend_events_has_required_fields.sql`
- `catch_all_viewport_impressions_match_product_impressions.sql`
- `missing_matching_request_viewport_impressions.sql`
- `missing_matching_request_events.sql`

Brand (`…/brand/sql/`):

- `catch_all_brand_impressions_has_required_fields.sql`
- `catch_all_impression_requests_has_required_fields.sql` (from `…/product/sql/`;
  join via `BRAND_IMPRESSIONS.request_id`, as below)
- `catch_all_brand_events_have_required_fields.sql`
- `catch_all_brand_bookend_events_has_required_fields.sql`
- `missing_brand_matching_impression_events.sql`
- `missing_brand_matching_request_events.sql`

Also `…/surface/sql/catch_all_surface_view_events_valid_surfaces.sql`,
always, and `catch_all_surface_view_events_has_required_fields.sql` when
the surface emits surface views. Surface views carry no
container, so both are surface-wide:

- Required fields: filter on `<SURFACE>`. A failure there covers every
  widget on the surface, so report it as ⚠️ (owner: surface owner), never
  as a blocking issue or a client fix for this container.
- Valid surfaces: do not filter on surface, or unknown tokens drop out of
  the scan. Run it on the last hour by event key only. Put a ⚠️ Issues
  line only for invalid tokens that start with or resemble `<SURFACE>`.
  Other surfaces (for example `ORDER_DETAILS` on a CART run) are not this
  container: omit them from Issues. This check is unknown tokens on
  surface-view events, not "this container appeared under the wrong
  surface" (that finding comes from probe 2).

Skip `origination_feature_coverage.sql` (ML table, not a logging check).
Skip browse / inspire / evaluate copies of the same catch-alls, with one
exception. When a catch-all excludes this container's surface and
the exclusion comment names a dedicated monitor (for example
`homepage_viewport_impressions_match_product_impressions.sql` for `HOME`,
or the brand-page files under `evaluate/brand_page/`), the catch-all never
scores these rows. Run that dedicated file instead, with the same scoping
rules. That exclusion still counts as cutover coverage.

## Scope and run

Copy the check query as written and keep its `FAILURE_REASON` CASE. Add
the Cost filters above to its `WHERE` (`created_at`, then `path` or event
key, then container and `app_os`), except where a file has its own rule
in this document. Those per-file rules win: backend-impression matching
filters the backend side by this container's paths and never adds a
container predicate on `PRODUCT_IMPRESSIONS` or `BRAND_IMPRESSIONS`;
request matching starts from client data fetch ids (request ids); surface-view files
filter on surface; legacy click keys filter on `PARAMETERS[6] =
'<LEGACY_CONTAINER>'`; legacy
submit keys in that same file filter on the agreed surface only and
never get a container predicate.

How those fields are stored: `../enable-impression-logging/references/event-fields.md`
(typed vs legacy slots, id renames, native vs SDUI pipes). Confirm the
assigned validator file if it names a different column. Backend
`product_impressions` / `brand_impressions`: `path`; container in
`product_surface_container` / `brand_surface_container`. Not logged for
impersonating employees.

- Backend `impression_requests` has no container column and no `app_os`.
  Never filter it on a container column or a guessed `path`. Join it by
  `request_id` to this container's own backend impressions (a
  one-day `IN (subquery)` times out the Snowflake MCP). The ids come from
  the hour ending one hour ago, the same lag rule as matching, because the
  newest hour's request rows may not have landed yet; the request scan adds
  one earlier hour of lookback. One hour of ids is enough to prove the
  fields are present. Keep it to rows labelled with
  this container: empty-container rows on a shared path belong to other
  tiles too, and production's catch-all file already audits every request.

  ```sql
  WITH ids AS (
    SELECT DISTINCT request_id FROM ANALYTICS.KINESIS.PRODUCT_IMPRESSIONS
    WHERE created_at >= DATEADD(hour, -2, CURRENT_TIMESTAMP())
      AND created_at < DATEADD(hour, -1, CURRENT_TIMESTAMP())
      AND product_surface_container = '<CONTAINER>'
      AND request_id IS NOT NULL
  )
  SELECT <the file's FAILURE_REASON CASE on r.*>, r.path, COUNT(*)
  FROM ANALYTICS.KINESIS.IMPRESSION_REQUESTS r
  JOIN ids ON ids.request_id = r.request_id
  WHERE r.created_at >= DATEADD(hour, -3, CURRENT_TIMESTAMP())
    AND r.created_at < DATEADD(hour, -1, CURRENT_TIMESTAMP())
  GROUP BY 1, 2
  ```

  Brand: `BRAND_IMPRESSIONS` and `brand_surface_container`. Report it
  grouped by `r.path` with no platform split, and say it covers the hour
  ending one hour ago. A miss on one path is judged on that path's count,
  not mixed with healthier paths.

Treat empty string as a miss (`IS NULL OR = ''`), matching the CASE.

Gate for required-fields and matching checks: apply each file's own threshold to each
platform and surface slice's failing count (all reasons combined), and
for backend impression and `IMPRESSION_REQUESTS` checks to each `path`
slice, so a miss on one platform, surface, or path is not diluted by the
others. The threshold is in the file (its
`HAVING` or threshold clause, for example
`catch_all_legacy_viewport_impressions_has_required_fields.sql` alerts at
over 1,000 events and at least 2% failing). Failing rows below the
threshold are not an issue; they are spoofed or stale traffic the
production monitor ignores too.

Those count floors assume a full day. Required-fields and matching
checks often run shorter (last hour, a 15-minute high-volume window, or
a 5-minute timeout retry). Judge each slice in two steps:

1. **Sample size.** If that slice's sample for the check (all rows,
   passing and failing) is under 50 — a platform and surface slice, or a
   `path` slice on backend impression and `IMPRESSION_REQUESTS` checks —
   the check is "Not checked" for that slice only (other slices are still
   judged), with its rate as a note, whatever the failure rate. This is a
   minimum sample, not a floor. Under 50 is common after a 1-hour request
   window or a narrowed timeout retry.
2. **Scaled floor.** At 50 or more, scale the file's count floor to the
   window that actually ran (one hour: a twenty-fourth; 15 minutes: a
   ninety-sixth; 5 minutes: a two-hundred-and-eighty-eighth) and keep the
   percentage cutoff unchanged. Otherwise a mid-volume container never
   reaches the floor and a real miss reads as spoofed.

Matching checks never end at "now": backend request and impression rows
land in Snowflake later than client events, so the newest client events
look unmatched (a window ending now showed 4 to 9% unmatched where the
hour before showed 0%). End every matching client window one hour ago: the
one-day window is `created_at >= DATEADD(hour, -25, CURRENT_TIMESTAMP())
AND created_at < DATEADD(hour, -1, CURRENT_TIMESTAMP())`, and the one-hour
window is `DATEADD(hour, -2, …)` to `DATEADD(hour, -1, …)`.

Matching checks are also different in their filters: keep each file's own
filters when scoping it (app version at least 26.6.0, `client_created_at` within two days,
impersonated traffic excluded, the backend side looked up from two days
before the window to one day after, and any mutes the file carries). The
backend lookback never shrinks, even when the client window is narrowed to
an hour: clients reuse cached layouts whose requests were made hours
earlier, so a short backend window reports false unmatched rates. Those
filters remove old app versions and stale cached events, which otherwise
show up as a small false unmatched rate. Then use the file's own threshold
(its `HAVING` or threshold clause) to decide whether it is an issue. That
clause is the source of truth; the table below is what the files said when
this was written, for when a file has no clause. If they disagree, follow
the file. Apply these per platform and surface slice, like required
fields. Do not slice client matching checks by backend `path`
(unmatched client rows have no joined path).

| Check file                                                     | Issue when                                                                           |
| -------------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| `missing_matching_request_viewport_impressions.sql`            | 300 to 2,000 events and at least 10% unmatched, or over 2,000 events and at least 5% |
| `missing_matching_request_events.sql`                          | over 300 events and at least 5% unmatched                                            |
| `catch_all_viewport_impressions_match_product_impressions.sql` | over 100 events and more than 5% unmatched                                           |

Brand files (`missing_brand_matching_impression_events.sql`,
`missing_brand_matching_request_events.sql`): use the volume and percentage
cutoff in the file's own `HAVING` or threshold clause. If a file has none,
use the product row for the same join (backend impression or request).

Below the threshold, report the match rate in the volume table but raise no
issue.

## Not covered by these checks

Variant coverage and pagination request-id continuity. When the context
lists variants, put "variant coverage" on the report's "Not checked" line
rather than implying it passed.

## Describing issues

Describe each issue in plain words, not internal class letters:

| Check family                    | Say                                                                |
| ------------------------------- | ------------------------------------------------------------------ |
| Required fields                 | Which field is missing, on which event and platform                |
| Matching request                | Client impressions with no matching backend request                |
| Viewport match product or brand | Client impressions with no matching backend impression             |
| Legacy versus new counts        | Which stream (legacy or new) is missing                            |
| Surface-view valid surfaces     | Surface value is missing or not a known surface                    |
| Container on the wrong surface  | Which other surface this container logged under, on which platform |
| Container missing in the window | Which container and platform had no rows                           |

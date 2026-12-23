# Reference: root-causing Impression Validator regressions

Concrete examples and search tactics for tracing an impression-validator regression to the emitting
code and the introducing PR. Guidance is platform-agnostic — discover concrete file/symbol names in
the live repo (they drift); this file gives worked cases to pattern-match against, not a fixed map.

## Worked examples

Real regressions triaged with this workflow. Match your ticket's shape to the closest one.

- **Missing surface/container field (backend)** — `FD-350788`, `BRAND_IMPRESSIONS` /
  `missing_brand_surface_container`, surface `/category-page/global_browse_recommended_brands`.
  A new surface started emitting brand tiles, but its click/event name was never registered in the
  mapping that derives the brand-surface-container, so the field was null for that surface only.
  Found the introducing PR via `git log` / `search_pull_requests` on the recommender and the
  event-name constant. Fix shape: register the surface/event in the mapping (+ add the enum value).

- **Missing identifier (backend)** — `FD-351562`, `BRAND_IMPRESSIONS` /
  `missing_data_fetch_candidate_id`, ~30–60k rows/day across brand surfaces. The data-fetch candidate
  id wasn't threaded through the impression-recording path for the affected surfaces — part of the
  broader request-id / data-fetch-identifier plumbing work (sibling ticket `FD-351353`, backend fix
  `Faire/backend#274508`, plus client changes to fetch request ids). Lesson: "missing id" failures
  often trace to identifier plumbing, and sibling tickets share a root cause — read linked tickets.

- **Legacy↔revamp mismatch (client / web)** — `FD-351559`,
  `catch_all_legacy_match_revamp_product_events`, `save_to_board` on web `BOARDS`, ~27% discrepancy.
  The revamped web logging over-emitted `save_to_board` events vs. the legacy path. Because step 1
  flagged `platform=web`, **client-first** went straight to the frontend; fixed in
  `Faire/frontend#72807`. Shows a fix can land in a client repo, not the backend.

## Finding the introducing PR

Once you've located the surface/mapping in the failing platform's repo:

- `git log` / `git blame` on the surface's recorder/producer file and the mapping/registry it should
  have been added to, bounded to around the regression onset date from step 1.
- `search_pull_requests` for the surface name or event-name constant to find the PR that added it.
- Capture the PR number, author, and reviewers — the fix step routes review back to them (in plain
  text, not `@`-mentions).

## Flag guard-test constraints for the fix

If the missing field is an enum or otherwise constrained value, note any naming-convention or schema
tests that guard its allowed values, and call them out in the root-cause report so the implementer
satisfies them before pushing (they commonly fail CI otherwise).

---
name: inspire-feed-review
description: >
  Review checklist for Inspire (home feed, product recs, layout) PRs. Covers code placement, blast radius
  awareness, experiment/setting hygiene, test efficiency, code organization, and architectural patterns specific
  to the home feed and product recommendation surfaces. Use this skill for PR review when the diff
  touches home-feed related code, including `layout/`, `backend-layout/`, product-recs paths, and
  search home-feed producer paths such as `search/**/home_feed/**`. Also use when writing, reviewing,
  or modifying code in layout, home feed, product recs, search templates, recommenders, or SDUI
  tile producers.
paths:
  - layout/**
  - backend/backend-layout/**
  - search/**/home_feed/**
  - "**/*SearchTemplateFactory.kt"
  - "**/*Recommender.kt"
  - "**/*TileFactory.kt"
  - "**/*HomeFeed*.kt"
  - search/**/recommendedproducts/**
  - "**/*ProductRec*.kt"
  - core/core-layout/**
  - search/search-client/**
  - core/core-search/core-search-settings/**
  - backend/backend-retailers/backend-retailers-settings/**
  - protos/src/main/proto/indigofair/search_service.proto
  - protos/src/main/proto/faire/layout/**
metadata:
  id: 7f3a1c9e-4d82-4a5f-b6e3-8c9d0e1f2a3b
  version: 11
  product_area: INSPIRE
file_review_triggers:
  - "layout/**/*.kt"
  - "core/core-layout/**/*.kt"
  - "core/core-search/core-search-settings/**/*.kt"
  - "backend/backend-retailers/backend-retailers-settings/**/*.kt"
  - "search/search-client/**/*.kt"
  - "protos/src/main/proto/indigofair/search_service.proto"
  - "protos/src/main/proto/faire/layout/**"
  - "**/backend-layout/**/*.kt"
  - "**/home_feed/**/*.kt"
  - "**/*HomeFeed*.kt"
  - "**/*SearchTemplateFactory.kt"
  - "**/*ProductRec*.kt"
  - "**/*Recommender.kt"
  - "**/*TileFactory.kt"
content_review_triggers:
  - "\\bHOME_FEED\\b|\\bHomeFeed\\b|home[_-]?feed"
  - "SearchTemplateFactory"
  - "productTileGridSettings"
  - "getAndRecordAssignmentOnGridView"
  - "LayoutEntitiesProvider"
  - "NewProductsFilterQueryProvider"
  - "RecursiveRoundRobin"
  - "ReplacingCandidateScore|ModelCandidateScore"
  - "candidateSetSize"
  - "rolloutStrategy|RolloutPattern"
---

# Inspire Feed Review Skill

## When This Skill Activates

Use this skill when writing, editing, or reviewing code in:

- `layout/`, `layout-migrating/`, `backend-layout/`
- `search/**/home_feed/**` producers, recommenders, or transformers
- Home feed producers, recommenders, or transformers
- Product recommendation surfaces (PDP, homepage, order details, email)
- Search template factories (`*SearchTemplateFactory`)
- SDUI tile/component builders
- Experiment settings that gate feed or recs behavior

Faire Review activates this skill automatically when `file_review_triggers` or
`content_review_triggers` in the frontmatter match the PR. Manual invocation is not
required for PR review. The shared-module and proto triggers also catch placement issues in
diffs that do not touch the owning service.

## Process

Review the full diff of each changed file. For every checklist section below, evaluate all
changed files against that section's rules and note every violation. After completing all
sections, present findings using the output format below. Do not stop early if violations
are found — finish every section before reporting.

## Output Format

Present violations as a numbered checklist. For each violation include:

1. **Section** — which checklist section it falls under
2. **Severity** — `[REQUIRED]` or `[RECOMMENDED]`
3. **File:line** — where the violation occurs
4. **Code snippet** — the problematic code
5. **Expected pattern** — what the correct code looks like

Example:

```text
1. [REQUIRED] Section 1: Blast Radius
   File: ProductRecsRetriever.kt:42
   Code: `if (MY_XP.get(session)) { filters.add(...) }`
   Fix:  Move this setting check into the home-feed-specific caller.
```

If no violations are found, state "No Inspire checklist violations found."

## Checklist

Work through each section below when reviewing or writing code in these areas. Every item
marked **[REQUIRED]** must be addressed before approval; items marked **[RECOMMENDED]** should
be raised as suggestions.

### Code Placement

- [ ] **[REQUIRED]** For new Inspire code, verify that settings, RPCs, and service-only helpers follow the [placement rules](../../../layout/README.md#inspire-code-placement), and check monolith reverse dependencies before approving additions to shared modules.

Check who consumes the new code, including whether any caller actually needs to share it. For additions
to a shared module, use the guide's Bazel query with the affected target or ask the author for the result
if you cannot run it. Report violations as required findings and name the owning module or proto file
where the new code should go. Do not flag unrelated changes or pre-existing placements.

---

### 1. Blast Radius — Surface & Traffic Scope

The most critical class of issue in Inspire code. Changes that look local often affect every
home feed surface (homepage, order details page, emails, offline jobs).

**[REQUIRED]** For every new setting check, filter, transformer, or query change, verify:

- Which surfaces will execute this code path? Homepage only, or also order details / email / offline?
- If the change should be homepage-only, is it gated to the correct surface (e.g., inside
  the homepage-specific function, not in a shared product-recs path)?
- If a setting uses `RetailerSession` for bucketing, confirm it does not block email or
  offline traffic where sessions are unavailable.

**[REQUIRED]** When adding a producer, transformer, or downranker to the feed graph:

- Confirm it is wired at the correct level (e.g., homepage-only vs. all home-feed surfaces).
- If it should not run for offline generation, add appropriate gating.

**[RECOMMENDED]** When adding a setting check inside a shared path (e.g., product-recs retriever,
ranker, or search RPC):

- Prefer moving the check into the surface-specific caller instead.
- If it must stay in the shared path, add a comment documenting the intended scope.

**Examples of blast-radius issues to catch:**

```kotlin
// BAD — runs for all product recs including PDP PYMLs, find-similar, Faire Source
fun getProducts(...) {
    if (setting.isOn()) { ... }  // unintentionally affects every surface
}

// GOOD — scoped to home feed only
fun getHomeFeedProducts(...) {
    if (setting.isOn()) { ... }
}
```

---

### 2. Experiment & Setting Hygiene

**[REQUIRED]** Experiment settings must use boolean values. Separate configuration maps
(e.g., query-size maps, weight maps) into `ConfigurationSetting`s.

```kotlin
// BAD — map value in an experiment setting
val MY_XP = ExperimentSetting<Map<String, Int>>(...)

// GOOD — boolean XP + separate config
val MY_XP = ExperimentSetting<Boolean>(...)
val MY_XP_QUERY_CONFIG = ConfigurationSetting<Map<String, Int>>(...)
```

**[REQUIRED]** Rollout procedure. Decide with this table first — do not treat
`traffic = ONE_HUNDRED_PERCENT` as a live 100% launch when a standard strategy
is present.

| Situation                                                                                                                                                                     | Finding?                                                                                                                                                                                              |
| ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `rolloutStrategy(RolloutPattern.STANDARD)` (1% → 10% → 100%) or `GRANULAR` (1% → 5% → 10% → 25% → 50% → 100%) plus `traffic = ONE_HUNDRED_PERCENT` on an **existing** setting | **Not a finding.** `ONE_HUNDRED_PERCENT` is the DSL target. settings-boss starts at 0% and advances stages via GitHub UI. Still a staged ramp if the same PR also changes client-version eligibility. |
| `traffic` jumps 0% → 100% (or another large step) with **no** `rolloutStrategy`                                                                                               | **Required finding** — instant full launch. Create at 0%, then ramp (start at 1%) or add `rolloutStrategy` in a follow-up.                                                                            |
| `rolloutStrategy` on a setting **CREATE**                                                                                                                                     | **Required finding** — settings-boss rejects this in production / prerelease.                                                                                                                         |

```kotlin
abTest(controlValue = false, treatmentValue = true) {
    traffic = ONE_HUNDRED_PERCENT
    rolloutStrategy(RolloutPattern.STANDARD)
}
```

**Still flag as premature / unsafe:**

- A traffic ramp (manual or via `rolloutStrategy`) while a prior code change
  is still deploying.
- Cleaning up the old path before the XP is at 100% treatment.

**[REQUIRED]** Verify the setting is exposed to all intended platforms. If it is a top-of-fold
component, backend bucketing may be sufficient and client exposure may be unnecessary.

**[REQUIRED]** Use on-view assignment recording (`productTileGridSettings.getAndRecordAssignmentOnGridView()`)
for XPs that measure product tile engagement. XPs using on-view consistently outperform those
that do not because it eliminates noise from page loads without actual viewing. The setting
must have `exposeToPages(PUBLIC)` when using on-view assignment.

**[REQUIRED]** Do not flag a `defaultTestValue` for differing from the current production
value. On a `FeatureToggleSetting` or `ExperimentSetting` it should be the expected post-rollout
value, so that tests exercise the end state, and it must differ from `defaultValue` or the
setting fails to initialize. Flag one that equals `defaultValue`. See
[faire-settings-backend](../faire-settings-backend/SKILL.md).

**[REQUIRED]** If assignment is being recorded for users who are not actually eligible for the
experiment (e.g., retailers without enough products to fill the treatment layout), flag it.
Only record assignments for users who can actually experience the treatment, otherwise
experiment metrics are polluted with ineligible users.

**[REQUIRED]** If there are multiple calls to `getAndRecordAssignmentOnGridView` for the same
setting in a single request path, flag the duplication. Assignment should be recorded once at
the highest applicable level — additional calls at lower levels should use plain `setting.get()`
instead.

**[RECOMMENDED]** Add a test segment in staging for the experiment. Create the segment with
enough lead time to check pre-test assignments before ramping traffic.

**[RECOMMENDED]** If a setting only needs to distinguish on/off, flag any unnecessary
`variants` or complex types as over-engineering. Use `ConfigurationSetting` (no `notifyAfter`
needed) for long-lived tunable values.

---

### 3. Test Quality & Efficiency

**[REQUIRED]** Remove unused injections and test dependencies. Flag any `@Inject` properties
that are never referenced in test methods.

**[REQUIRED]** Each test must clearly indicate which experiment/setting it validates. Use
descriptive test names.

```kotlin
// BAD
fun `test homepage`() { ... }

// GOOD
fun `homepage returns local products when LOCAL_HUB_XP is on`() { ... }
```

**[REQUIRED]** When adding a new query or producer, add a dedicated test that confirms the
query does **not** fire when its setting is off. This catches regressions if someone removes
the eligibility check later.

**[RECOMMENDED]** If a test creates more entities than necessary (e.g., 30+ products when
3-10 would suffice), flag the setup as heavyweight. Creating many products adds cost via
writes and Elasticsearch indexing, slowing CI. Suggest smaller test values for page sizes,
caps, and limits to match the reduced entity count.

**[RECOMMENDED]** Add comments to tests explaining what is being tested and why, especially
for complex integration tests. If a test name says "M1.5" or "NUX," make sure the test
actually exercises that specific code path.

**[RECOMMENDED]** When a test asserts on score chains, ranking logs, or impression data,
explicitly check the mapped values — not just key existence.

**[RECOMMENDED]** When migrating tests, confirm that moved tests still exercise the same
code paths. A passing test that no longer triggers the relevant logic is a silent failure.

**[RECOMMENDED]** Consider moving shared test setup (entities used in most tests) into
`@Before` / setup methods to reduce duplication across test methods.

---

### 4. Code Organization

**[REQUIRED]** Private functions go at the bottom of the file, below public/internal functions.

**[REQUIRED]** Use named parameters when calling functions with multiple arguments, especially
when arguments span multiple lines.

```kotlin
// BAD
searchTemplate.create(retailerToken, 100, true, "HOME_FEED", listOf())

// GOOD
searchTemplate.create(
    retailerToken = retailerToken,
    pageSize = 100,
    includeAds = true,
    surface = "HOME_FEED",
    filters = listOf(),
)
```

**[REQUIRED]** If producer code contains inline numeric literals (e.g., fallback values,
thresholds, sizes), flag it as a violation and suggest extracting them into named constants.

**[REQUIRED]** If code references a setting by a raw string (e.g., `"MY_SETTING_NAME"`) instead
of the actual `Setting.name` property, flag it. Use `MySetting.MY_SETTING.name` to keep
references type-safe and refactor-friendly.

**[RECOMMENDED]** Add a comment explaining each producer's purpose when creating new ones.
When adding M1.5-specific or surface-specific queries, comment which ones are surface-specific
so future readers can tell at a glance.

**[RECOMMENDED]** If a class name is excessively long (especially AI-generated verbose names),
flag it and suggest a concise alternative. Prefer `TrendingGNNQuerySearchResultsProducer` over
`NewProductsLongTermPreferenceGNNTrendingQuerySearchResultsProducer`.

**[RECOMMENDED]** When moving code to a new module, verify the package path is clean
(no redundant segments like `com.faire.layout.homepage.page_generation.`).

**[RECOMMENDED]** Add `TODO(owner)` comments when deferring follow-up work, especially if
the original author may not be available to complete it.

---

### 5. Architectural Patterns

**[REQUIRED]** Use existing infrastructure rather than reinventing:

- Use existing search-client wrappers (`Search*Client`) instead of making direct RPC calls
  from layout.
- Use existing test helpers (e.g., `addProductClicks`, `recommendedProductsSearchTestHelper`)
  instead of duplicating setup logic.
- Use `LayoutEntitiesProvider` for entity access in layout code.
- Use `searchProductsCache` when you need a brand token for a product instead of making a
  separate DB/ES query.
- Use `NewProductsFilterQueryProvider` (via `newProductsFilterQueryProvider.getQuery()`) for
  new-products date filters instead of manually constructing date range queries. This
  maintains consistency in how "new product" is defined across surfaces.
- Use `elasticsearchQueryBuilderFactory.create()` for constructing queries (preferred over
  `input.primaryRelevanceQuery.queryBuilder`).
- For a new Search RPC, split the work into separate PRs: service proto -> Search RPC ->
  RPC wrapper in `search-client` -> Layout integration. Keep Layout-specific logic in
  `layout/src` and apply the [placement rules](../../../layout/README.md#inspire-code-placement)
  when choosing the wrapper's Bazel target.

**[REQUIRED]** Standard product-tile carousels on the logged-in retailer and Markets homepages pass `HomepageProductCarouselStyle` to
`buildProductCarousel` (`CAROUSEL_STYLE`, `containerStyle`, `Cta.button` and the CTA label as
`slateActionFallbackLabel`), and their unit tests call `assertHomepageProductCarousel` on app and
web. See the [homepage product carousel guide](../../../layout/src/main/kotlin/com/faire/layout/homepage/.agents/skills/homepage-product-carousels/SKILL.md).

**[REQUIRED]** When adding a transformer to the home feed pipeline:

- Transformers run in sequence. The shuffler must remain last. New transformers go before
  the shuffler.

**[RECOMMENDED]** When adding a transformer, ask the PR author to confirm there are no
active transformer-pipeline bugs in `#f-inspire-feed` before merge. Do not block the
review on this — surface it as a reminder. An agent cannot check Slack itself.

**[REQUIRED]** If `require()` or `check()` appears in an init block or request path, flag
it as a violation. These will crash the entire request if an invariant is violated. The fix
is to log an error and return a safe fallback (e.g., empty list). Reserve hard failures for
truly unrecoverable states only.

**[REQUIRED]** If an abstract class has only one concrete subclass, flag it as a violation.
The logic should be inlined into the concrete class. Extract a base class only when a second
implementation is actually needed.

**[REQUIRED]** If an abstract class ending in `QueryGenerator.kt` hardcodes its query name
instead of accepting it as a constructor or method parameter, flag it. All subclasses of a
shared query generator will produce indistinguishable query names, breaking per-query metrics
and debugging.

**[RECOMMENDED]** When adding retrieval queries to the feed graph:

- Wire eligibility checks into the input producer so unnecessary queries are not fired.
  Every producer that is wired into the graph creates a thread — unnecessary producers
  add overhead even when they return empty results.
- Confirm `candidateSetSize` applies per-query when using multi-run query templates.
  When a change uses multi-run queries with `candidateSetSize`, flag the total retrieval
  volume (number of queries x candidateSetSize) and ask the author to confirm the total
  is intentional and aligned with the search infrastructure team.
- Use `RecursiveRoundRobin` for multi-run queries.
- If shared data (e.g., strongly engaged brands, recently carted C3 categories) is fetched
  inside a query-running producer, flag it and suggest extracting into a standalone prereq
  producer so multiple downstream producers can reuse the result without redundant fetches.

**[RECOMMENDED]** If a filter appends an empty list to a query clause (e.g., empty `NOT IN`),
flag it. An empty NOT IN can produce unexpected query behavior. Add a guard to skip the clause
when the list is empty, and add a test confirming the behavior.

**[RECOMMENDED]** When extracting logging or shared logic into helper classes, ensure the
helper encapsulates the full workflow so callers cannot accidentally skip a step. A single
all-encompassing function is more robust than requiring callers to invoke multiple steps in
the correct order.

**[RECOMMENDED]** For ranking/scoring:

- Use `ReplacingCandidateScore` instead of `ModelCandidateScore` to avoid accidentally
  overwriting the entire score chain in logs.
- Ask the author to confirm with `#f-personalization-ranker` that the ranking model
  version is current. Do not claim to have checked Slack.

**[RECOMMENDED]** For pagination:

- True pagination does not work out of the box with search. The pattern is to fetch a large
  page from search and break it into client pages in layout.
- Check how visually similar products or home feed handles pagination before implementing
  a custom solution.

**[RECOMMENDED]** When the same query generation logic is used across multiple surfaces
(CatNav, Brand Page, Home Feed), check whether a shared implementation exists or can be
created to avoid duplicating retrieval code across surfaces.

---

### 6. Naming & Readability

**[REQUIRED]** Use descriptive, specific names for query names, settings, and filters.
Vague names create confusion when multiple teams reuse them.

```kotlin
// BAD — vague name, unclear which "frequently viewed" definition is used
val FREQUENTLY_VIEWED_BRANDS_FILTER = ...

// GOOD — specific to feed's definition
val HOME_FEED_FREQUENTLY_VIEWED_BRANDS_FILTER = ...
```

**[RECOMMENDED]** When naming producers or queries, drop unnecessary prefixes/suffixes
that add length without clarity. Prefer `GNNTrendingProducts...` over
`NewProductsLongTermPreferenceGNNTrending...`.

**[RECOMMENDED]** Variable names should describe the semantic meaning, not the type.
Prefer `retailerCreatedWithinLastDay` over `isRecentRetailer`.

---

### 7. AI-Generated Code Vigilance

**[REQUIRED]** When reviewing AI-generated PRs:

- Check for messy imports — AI often adds fully-qualified `com.faire.xxxx` imports instead
  of using import statements.
- Check for unintentional formatting or content changes in unrelated files.
- Check for unused injections or dependencies introduced by AI scaffolding.
- Check for blank lines or whitespace-only changes introduced by AI cleanup tools.
- Verify AI did not remove parameters that are still needed or add unnecessary parameters.

---

### 8. PR Scope

**[REQUIRED]** Large PRs that mix concerns will be blocked. PRs should be scoped to a single
logical change. Split into:

- Setting creation in one PR.
- New anchor/query producer in another.
- Search RPC + search-client in another.
- Layout integration in another.
- Setting rollout in a final PR (`rolloutStrategy(RolloutPattern.STANDARD)`
  with `traffic = ONE_HUNDRED_PERCENT` on an existing setting is the standard
  staged ramp, not a same-PR instant 100% launch).

**[RECOMMENDED]** Use `gh stack` (see `gh-stack`) to manage multi-PR sequences.

---

### 9. Cross-Surface & Infrastructure Awareness

**[REQUIRED]** When changing retrieval queries or query volume, coordinate with the search
infrastructure team. Post details to the relevant Slack channel (e.g., `#temp-scaling-email-search-endpoint`)
so the team can verify Elasticsearch cluster impact.

**[RECOMMENDED]** If a change adds latency to any path that runs per home feed request (e.g.,
checking for active market events, querying an external data source), flag it and ask whether
the check can be cached, moved to a less-frequent path, or gated behind a setting.

**[RECOMMENDED]** For email surfaces that fan out many queries (e.g., 40+ via multi-interest
anchors), prefer throttling concurrency (e.g., 5 at a time) over hard-limiting the number of
queries. Throttling preserves the same output quality with higher latency, while hard limits
silently drop retrieval sources.

**[RECOMMENDED]** When the same component exists across surfaces (e.g., insider banners on
homepage, CatNav, search), check how the fix or change applies to other surfaces. A fix
scoped to one surface may be a bandaid if the root cause affects all surfaces.

**[RECOMMENDED]** If a proto field or tile is being deprecated, verify the replacement is
fully functional first. If the replacement is not yet usable, flag the deprecation as
premature.

---

## Quick Reference: Common Mistakes

| Mistake                                                  | Fix                                                        |
| -------------------------------------------------------- | ---------------------------------------------------------- |
| Setting check in shared product-recs path                | Move to surface-specific caller                            |
| Map/complex type in ExperimentSetting                    | Use boolean XP + separate ConfigurationSetting             |
| Session-based bucketing for all surfaces                 | Confirm email/offline traffic is not blocked               |
| New transformer added after shuffler                     | Move before shuffler (second-to-last position)             |
| Direct RPC call from layout                              | Use or create a search-client wrapper                      |
| Heavyweight test setup for simple assertion              | Reduce entity count and use smaller test values            |
| AI-generated fully-qualified imports                     | Replace with import statements                             |
| Cleaning up old code before XP is at 100%                | Launch XP first, then clean up in follow-up PR             |
| 0% → 100% **with** `rolloutStrategy(STANDARD\|GRANULAR)` | Not a finding — settings-boss staged ramp                  |
| 0% → 100% **without** `rolloutStrategy`                  | Instant launch; use `rolloutStrategy` or ramp in stages    |
| Manual date-range query for "new products"               | Use `NewProductsFilterQueryProvider.getQuery()`            |
| `require()` / `check()` in request path                  | Log error + return safe fallback instead                   |
| Abstract class with single implementation                | Inline logic; extract base only when needed                |
| Missing on-view assignment recording                     | Use `getAndRecordAssignmentOnGridView()`                   |
| XP without `exposeToPages(PUBLIC)`                       | Required when using on-view assignment                     |
| Magic number fallbacks without constants                 | Define named constants                                     |
| Large multi-concern PR                                   | Split into setting, producer, RPC, layout, rollout PRs     |
| Multi-run queries with `candidateSetSize`                | Flag total volume; ask author to confirm with search infra |
| Fix scoped to one surface for cross-surface bug          | Check all affected surfaces                                |
| Toggle/XP `defaultTestValue` equals `defaultValue`       | Set it to the expected post-rollout value                  |
| Multiple assignment recording calls per request          | Record once at highest level; use `setting.get()` below    |
| Assignment recorded for ineligible users                 | Gate assignment on eligibility (e.g., enough products)     |
| Hardcoded query name in shared generator                 | Accept query name as a parameter                           |
| Raw string for setting reference                         | Use `Setting.name` property instead                        |
| Shared data fetched inside query producer                | Extract into standalone prereq producer for reuse          |
| Empty filter list appended to query clause               | Guard with emptiness check; add test for empty case        |
| Latency-adding check on hot path                         | Cache, gate behind setting, or move to less-frequent path  |
| Email fan-out hard-limited instead of throttled          | Throttle concurrency to preserve output quality            |

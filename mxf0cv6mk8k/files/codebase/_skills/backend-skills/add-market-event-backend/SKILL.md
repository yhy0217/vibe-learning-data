---
name: add-market-event-backend
description: Bootstrap the backend code changes for the next recurring "Faire Market" promotional-event cycle in two PRs — phase 1 (PromotionalEventType enum, BrandDiscount.Type enum and the hand-maintained market lists) and phase 2, run only after phase 1 is deployed (ALL_PROMOTIONAL_EVENTS_CONFIGURATION settings). Only run this when a human explicitly asks for it by name — do not self-trigger from a description match. Pairs with the add-market-event-frontend skill in Faire-frontend — run both to fully bootstrap a cycle.
disable-model-invocation: true
metadata:
  id: 894c4b02-55f7-4f2a-a2b7-df7bd6ab2b15
  version: 6
  product_area: MARKET_HUB
---

<EXTREMELY-IMPORTANT>
MUST NOT invent colors, image URLs, dates, or promo codes. Every value not explicitly supplied by
the caller MUST be copied verbatim from the immediately previous cycle, or the skill MUST stop
and ask.
</EXTREMELY-IMPORTANT>

# Add Market Event Skill (Backend)

Bootstraps the recurring backend edits for a new Faire Market cycle — the same edits hand-made
every cycle since `FAIRE_SUMMER_MARKET_2020`, made deterministic. It is always **two PRs**, in
order, because Settings are applied at merge and any service that hasn't deployed the new enum
would read the unknown name as null and NPE (this is how every prior cycle was done: FSM25
Faire/backend#187215 then Faire/backend#187314, FWM26 Faire/backend#210033 then a follow-up, FSM26
Faire/backend#255950 then a follow-up):

1. **Phase 1 — enums and code lists (10 files).** Two independent proto enums
   (`PromotionalEventType` and the unrelated `BrandDiscount.Type`) and the places that enumerate
   market events by hand. Touches no setting values. Merge it and deploy it to every service.
2. **Phase 2 — settings (1 file).** `PromotionalEventSettingConfigurationModule.kt` only. Run it
   only after phase 1 is deployed everywhere. Never put phase 1 and phase 2 in the same PR.

Companion: `add-market-event-frontend` in Faire-frontend covers the matching frontend changes. Tell
the caller to run it only after phase 1 is merged, deployed to every service, AND the proto changes
have been regenerated into `@faire/web-api--source` — not immediately after merge. It does not need
phase 2. If that repo isn't in this session, tell the caller to run it there — the two aren't wired
together automatically, since Faire skills are discovered per-repo.

## Required Inputs

Ask for any of these that are missing. Do not guess or estimate.

**Phase 1:**

- `eventKey` — e.g. `FAIRE_MARKET_JANUARY_2027`, following `FAIRE_MARKET_<MONTH>_<YEAR>` with the
  full month name (never an abbreviation like `JAN`).
- `promoCode` — the exact promo code string for this cycle, used as `eventDefaultPromoCode`. Casing
  has varied between cycles (`FaireMarket_Jan27`, `FAIREMARKET_JUL26`), so use the caller's value
  verbatim; never derive it from `eventKey`.

**Phase 2 (additionally):**

- The 6 event dates/times (Eastern time, `DateTimes.EASTERN_TIMEZONE`): `brandPortalLaunchTime`,
  `marketListLaunchTime`, `retailerPreShowLaunchTime`, `insiderEarlyAccessStartAt`, `startAt`,
  `endAt`. STOP and ask if any is missing — never estimate one by adding months to the previous
  cycle's date.
- `preComputeHomepageLaunchTime` is NOT an input — always derive it: 1:00 PM Eastern, exactly 3
  calendar days before the `insiderEarlyAccessStartAt` date (Insider Day at 12:00 AM; e.g. Insider
  Day on Jan 19 → Jan 16 at 1:00 PM). Use calendar-date arithmetic so month/year boundaries work
  (e.g. Insider Day on Jan 2 → Dec 30 of the previous year). Ignore any caller-supplied value
  that disagrees and flag the discrepancy.
- `newPalette` (optional) — only if design explicitly wants new colors/assets this cycle.
  Default: none — copy the previous cycle's palette and images forward verbatim, matching
  practice since FSM24.

## Phase 1 — Closed Change List

Make exactly these edits. Make no other change — in particular, do NOT touch
`PromotionalEventSettingConfigurationModule.kt` in this PR.

### 1. `protos/src/main/proto/indigofair/promotional_events.proto`

Exactly one `PromotionalEventType` value has `(eventIsFeaturedEvent) = true` at any time (the
outgoing market). Add the new value after the highest existing number:

```proto
  {{EVENT_KEY}} = {{NEXT_ID}} [
    (eventGroup) = MARKET,
    (eventIsFeaturedEvent) = true,
    (eventWithDiscountMatchType) = "{{EVENT_KEY}}",
    (eventDefaultPromoCode) = "{{PROMO_CODE}}"
  ];
```

Then, on the value that currently has `(eventIsFeaturedEvent) = true` in the live file, remove
that attribute and add `deprecated = true,` as the first attribute instead:

```diff
   {{PREVIOUS_EVENT_KEY}} = {{PREVIOUS_ID}} [
-    (eventGroup) = MARKET,
-    (eventIsFeaturedEvent) = true,
+    deprecated = true,
+    (eventGroup) = MARKET,
     (eventWithDiscountMatchType) = "{{PREVIOUS_EVENT_KEY}}",
     (eventDefaultPromoCode) = "{{PREVIOUS_PROMO_CODE}}"
   ];
```

Don't add a blank line between that entry and the new one — match whatever spacing already exists
between the two most recent entries in the live file (this enum is inconsistent about blank lines
between older entries, but the newest ones are adjacent with none).

Don't touch any other enum value. This adds a field rather than removing one, so no `reserved`
declaration is needed (see the proto compatibility rules in `AGENTS.md`). No separate manual
codegen step is needed — this repo is Bazel-based, so the Kotlin bindings compile automatically
when steps 3–5 are built; use the `run-bazel` skill if you want to build/validate the touched
targets directly.

See `references/promotional-event-type-history.md` for multiple real worked transitions and a
caveat on `eventDefaultPromoCode` casing (it isn't perfectly consistent historically — don't
over-fit to one example).

### 2. `protos/src/main/proto/faire/promos/promos.proto`

A _separate_, independently-numbered enum (`message BrandDiscount { enum Type { ... } }`) that
`PostOrderSummaryCalculator` (step 3) imports from directly — step 1 does not create this value,
and skipping this step means step 3's import references a constant that doesn't exist yet.

This enum is shared with dozens of unrelated discount types (not just markets), so the next field
number is the highest number used _anywhere in this enum_, not just among market entries — check
the live file; don't assume a nearby example is still current.

Add the new value with a doc comment matching the existing convention (Summer for July markets,
Winter for January markets):

```proto
    /** The discount was matched by Faire during Faire {{SEASON}} Market {{YEAR}}. */
    {{EVENT_KEY}} = {{NEXT_ID}};
```

Then mark the previously-current market value (the most recent `FAIRE_MARKET_*` /
`FAIRE_SUMMER_MARKET_*` / `FAIRE_WINTER_MARKET_*` entry without `deprecated = true`) as deprecated:

```diff
-    {{PREVIOUS_EVENT_KEY}} = {{PREVIOUS_ID}};
+    {{PREVIOUS_EVENT_KEY}} = {{PREVIOUS_ID}} [deprecated = true];
```

Don't touch any non-market value in this enum — it's large and mostly unrelated to markets.

See `references/brand-discount-type-history.md` for real worked examples and the exact numbering
rule.

### 3. `backend/backend-orders/src/main/kotlin/com/faire/orders/post_order_summary/PostOrderSummaryCalculator.kt`

a. Import `BrandDiscount.Type.{{EVENT_KEY}}`, alphabetically, next to the other `FAIRE_MARKET_*`
imports. (This is the enum value step 2 just created — not step 1's.)
b. Add `{{EVENT_KEY}}` to the matching branch of the `when (discount.type)` block — January →
winter (`SummaryItem.Type.FAIRE_WINTER_MARKET`), July → summer (`...FAIRE_SUMMER_MARKET`). Any
other month: STOP and ask which branch applies; every cycle to date has been Jan/July.
c. Add `{{EVENT_KEY}}` to the matching companion set too — `FAIRE_WINTER_MARKET_DISCOUNT_TYPES`
or `FAIRE_SUMMER_MARKET_DISCOUNT_TYPES` (in the `companion object`). The `when` is exhaustive
by design (a compile error catches a full miss), but the companion set doesn't fail to compile
if you forget it — update both.

See `references/post-order-summary-history.md` for the real current `when` block and companion
sets, worked in full.

### 4. `backend/backend-brand-promos/src/main/kotlin/com/faire/promotional_events/RealPromotionalEventHelper.kt`

No change. This file no longer lists market events by hand: `hasEnrolledEvent` dispatches on
`PromotionalEventType.group`, which step 1's enum value already carries. Earlier cycles added each
new event here; don't.

### 5. `core/core-brand-promos/src/main/kotlin/com/faire/brand/promos/RealDiscountMatchingCapsCalculator.kt`

This one is the dangerous one to skip: `matchDiscountForLegacyEvents` is a `when` with
`@Suppress("ElseCaseInsteadOfExhaustiveWhen")` and an `else -> DiscountMatchingCaps(0L, 0L)`. If
the new event isn't added here, it doesn't fail to compile — it silently gets a **zero** discount
matching cap and zero free-shipping match in the "edit brand order" flow, instead of the intended
5%.

a. Import the new enum value, alphabetically, next to the other `PromotionalEventType.FAIRE_MARKET_*`
imports.
b. Add `{{EVENT_KEY}}` as the last entry of the generic group that returns
`DiscountMatchingCaps(matchedDiscountCap = 5_00L, freeShippingMatchedDiscount = 0L)` — not the
earlier special-cased entries (`FAIRE_WINTER_MARKET_2021`, `FAIRE_SUMMER_MARKET_2021`,
`FAIRE_WINTER_MARKET_2022`), which have their own one-off caps and are historical, not a
pattern to extend.

### 6. Other hand-maintained lists of market discount types

Each of these enumerates `BrandDiscount.Type` market values by hand and needs the new value
added, following the existing ordering in each list (oldest → newest, new value last):

- `orders/orders-migrating/orders-migrating-persistence/src/main/kotlin/com/faire/orders/brand_orders/DbBrandDiscount.kt`
  — the exhaustive `when (type)` in `shouldShowToBrands()`: add `Type.{{EVENT_KEY}}` next to
  `Type.FAIRE_MARKET_JULY_2026`-style entries (compile error if skipped, but in a module the
  step 3–5 builds don't touch). Also add it to
  `orders/orders-migrating/orders-migrating-persistence/src/test/kotlin/com/faire/orders/brand_orders/BrandDiscountVisibilityTest.kt`
  (brand-funded list), or the test NPEs.
- `backend/backend-orders/src/main/kotlin/com/faire/brand_orders/DedupeBrandOrderDiscountsCalculator.kt`
  — import, `MARKET_BRAND_DISCOUNT_TYPES`, and the second market list further down the file.
- `backend/backend-orders/src/main/kotlin/com/faire/orders/metrics/IncentiveSpendCounterMetric.kt`
  — add `BrandDiscount.Type.{{EVENT_KEY}}` next to the other market types.
- `core/core-cache/core-cache-scope-api/src/main/kotlin/com/faire/core/cache/CacheScope.kt`
  — `KNOWN_BAD_CACHES`: add `"{{EVENT_KEY}}AnalyticsCalculator.afterPromotionalEventResponseCache"`,
  `"{{EVENT_KEY}}AnalyticsCalculator.duringPromotionalEventResponseCache"` and
  `"MarketsPromotionalEventAnalyticsCalculator.faireMarketsAnalyticsCache{{EVENT_KEY}}"`.
- `crm/src/main/kotlin/com/faire/crm/orders/DbCrmBrandDiscount.kt` — `FAIRE_DIRECT_BENEFIT_TYPES`
  (market discounts counted toward Faire Direct savings): add the import and the new value last.

Before finishing, run `git grep -ln '{{PREVIOUS_EVENT_KEY}}' -- . ':!*.md' ':!.agents'`
(`:!.agents` excludes the skill's own reference files, which legitimately contain the previous event
key as examples) and exclude test fixtures that merely use the previous event as sample data. For
each unlisted non-test source file it returns: if it contains a hand-maintained list of market
event types (same pattern as steps 3–5), add the new value following the same convention and add
the file to the PR. If its purpose is unclear, STOP and ask the caller before touching it. Do not
add any file to the PR that would fail the phase1 file-count check without a corresponding update
to `PHASE1_EXPECTED_FILES` in the validation script.

## Phase 2 — Settings (separate PR, after phase 1 is deployed)

Do not start this until phase 1 is merged AND deployed to every service. Confirm with the caller
(or the deploy dashboards) and say so in the PR description. Settings are applied at merge via
Admin2, so merging early causes NPEs in any service still running the old enum.

Also check before opening: other open PRs that modify
`PromotionalEventSettingConfigurationModule.kt` will make the Settings check fail with a
conflict, because this PR updates `LAST_EVENT` dates. Coordinate with those authors or wait
for them to land.

Make exactly this edit, nothing else:

### Settings file: `core/core-promotional-events/core-promotional-events-settings/src/settingsValues/kotlin/com/faire/promotional_events/PromotionalEventSettingConfigurationModule.kt`

a. Import the new enum value, alphabetically, next to the existing
`PromotionalEventType.FAIRE_MARKET_*` imports.
b. Move the current `LAST_EVENT` into `PAST_EVENTS_LIST` (append — it's chronological), re-indented
one level, but WITHOUT its `images = Images(...)` block — only the featured event may carry
`images`, and `PromotionalEventSettingConfigurationTest` fails with "event not to be featured
shouldn't have images" otherwise. Everything else (including `mainStyle` and `blogUrl`) is moved
verbatim.
c. Replace `LAST_EVENT`:

```kotlin
private val LAST_EVENT = CurrentPromotionalEventResponse(
    event = PromotionalEvent(
        eventType = {{EVENT_KEY}},
        eventName = "Faire Market",
        mainStyle = Style(/* copy verbatim from the moved LAST_EVENT.event.mainStyle unless newPalette was supplied */),
        images = Images(/* copy verbatim from the moved LAST_EVENT.event.images unless newPalette was supplied */),
        onlyStyleHighlightedForPromotionalEvent = false,
        eventGroup = MARKET,
        logoUrl = /* copy verbatim unless newPalette was supplied */,
        blogUrl = null,
    ),
    brandPortalLaunchTime = /* from inputs */,
    marketListLaunchTime = /* from inputs */,
    retailerPreShowLaunchTime = /* from inputs */,
    preComputeHomepageLaunchTime = /* derived: 1 PM Eastern, 3 days before the insiderEarlyAccessStartAt date */,
    insiderEarlyAccessStartAt = /* from inputs */,
    startAt = /* from inputs */,
    endAt = /* from inputs */,
)
```

- `blogUrl` stays `null` until the market ends — it's set in a follow-up edit to this same field
  once the recap blog post exists (this is the checklist's "Update blog_url" task; same field,
  edited a second time later). Don't fabricate a URL now.
- If `newPalette` was supplied, use it — but don't invent anything the caller didn't give you
  (e.g. don't guess a CDN hash for a "new" image); ask for whatever's missing.

See `references/last-event-full-example.md` for the exact, complete field list (it's easy to
drop a less-obvious one like `componentTitlePrefixIconType` or `preShowEnrolledlayoutElementColors`
when copying by hand) and notes on which sub-values are safe to copy verbatim vs. need attention.

d. Leave `AFTER_PROMO_EVENT_ANALYTICS_EVENT_TYPE` alone — it already resolves dynamically via
`LAST_EVENT.getPromotionalEventType()`, so (c) updates it automatically. No `promotional_discount_matching_caps` rows
need seeding for the featured event: `DefaultDiscountMatchingCapResolver` supplies the standard
caps when no default row exists, and a row only overrides them. To change a cap, update the
resolver constant and also delete or update any stored default rows for that event (a stored row
wins over the resolver); audience-specific caps still need rows, written by a one-off backfill.

## After Making the Changes

1. Run `bash .agents/skills/add-market-event-backend/scripts/validate-market-event-diff.sh <base-branch> <phase1|phase2>`
   — checks exactly one `PromotionalEventType` value is featured and that exactly the expected
   files changed (10 for `phase1`; only the settings file for `phase2`). `phase2` also checks that
   colors were copied forward (warns, doesn't fail, if not — a deliberate `newPalette` cycle is a
   legitimate exception) and that `preComputeHomepageLaunchTime` is 1 PM, 3 days before Insider Day.
2. Fix anything it flags before opening a PR.
3. Run targeted tests only (per `AGENTS.md`).
   - Phase 1: `orders-migrating-persistence`'s `BrandDiscountVisibilityTest`;
     `backend-orders`'s `PostOrderSummaryCalculatorTest` / `PostOrderSummaryDiscountGroupingTest`;
     `core-promotional-events-settings`.
     No dedicated unit test currently covers
     `RealDiscountMatchingCapsCalculator.matchDiscountForLegacyEvents` — don't invent one claiming
     coverage that doesn't exist; flag it in the PR description as untested if it stays that way.
   - Phase 2: `core-promotional-events-settings`
     (`PromotionalEventSettingConfigurationTest`).

## Out of Scope

- `FE_FAIRE_MARKET_SOCIAL_ASSETS_LINK_*` / help-centre-article settings — versioned per-cycle,
  gated on real URLs from marketing. Start with the shared `faire-settings` skill (with
  `faire-settings-frontend` in `Faire/frontend` for frontend-local details) once ready.
- Running any backfill (`SplitPromoCollectionsForMarketBackfill`,
  `RetailerBrandFollowsMyBrandsBackfill`, `AfterPromoEventTask`) — a runtime trigger, not a code
  change.
- Conductor Campaign setup — use `conductor-campaign-config`.

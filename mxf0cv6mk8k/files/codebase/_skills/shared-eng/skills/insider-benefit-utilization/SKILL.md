---
name: insider-benefit-utilization
description: >
  Use this skill when reading or displaying existing Insider benefits on product surfaces
  (badges, free shipping, thresholds, cart, search, checkout) via CoreInsiderBenefitService —
  not when deciding or granting benefits. Helps agents pick the right API, avoid retailers
  service internals, and show membership benefits without re-learning Insider consumption
  patterns. Do not use in the retailers service, for Guice wiring (insider-connect-core-benefits),
  benefit-granting, pipeline changes, or Insider internals.
metadata:
  product_area: INSIDER
  id: 1b6cb23e-b97e-4216-92f3-cfb25e95ac25
  version: 8
---

# Insider Benefit Utilization

Use this skill when a product surface needs to **read and display** already-computed Insider
benefits — not when changing who gets coverage or how benefits are granted.

**Why this exists:** Product teams repeatedly wire badges, free shipping, and thresholds on
search, cart, layout, and checkout without a single guide for `CoreInsiderBenefitService`.
Agents otherwise default to `getBenefitsByBrandExtended` (two RPC paths), call
`retailers-insider` directly, or mix up consumption vs benefit-decision work. This skill is
**utilization only** — how to fetch and show benefits that already exist.

The public API is `CoreInsiderBenefitService` in
`core/core-insider/core-insider-api/src/main/kotlin/com/faire/retailers/insider/CoreInsiderBenefitService.kt`.

For **Guice modules, Gradle deps, and `ClientInsiderFreeShippingCheckerModule`**, use
**`insider-connect-core-benefits`** if available — do not duplicate that guidance here. If
that skill is not accessible, inject `CoreInsiderBenefitService` in the service constructor,
add `core-insider-api` (copy related modules from a sibling service's `build.gradle.kts`),
and install `InsiderCoreModule` plus `ClientInsiderFreeShippingCheckerModule`.

## Do Not Use This Skill For

### Retailers service (hard stop)

Do **not** use this skill when the work is in the **`retailers` service** (including
`retailers-insider`). That is where Insider benefits are **implemented** — pipelines,
persistence, granting logic, and RPC handlers. Product-surface consumption patterns do not
belong there.

If the task touches `retailers-insider`, `RetailersInsiderBenefitService`, or benefit
computation internals, stop and say this is **foundational/infra** work owned by Insider,
not benefit utilization on a consumer surface.

### Other out-of-scope work

- Benefit-granting rules, model coverage, free-shipping **pipeline** changes
- Calling `RetailersInsiderBenefitService` or concrete `DataLoader` implementations from
  consumer services
- **Service wiring only** — use `insider-connect-core-benefits` instead

## Stay Lean

Use the minimal API that answers the specific question. Only add `FreeShippingService` when
you need to compare against brand promos or show winning free-shipping offers.

- Do not recommend retailers `GetInsiderBenefits` gRPC from consumer services that already
  inject `CoreInsiderBenefitService`.
- Do not pull in `CoreInsiderBrandLabelBuilder` unless the task is label copy.
- Do not suggest `insiderDisplayedThreshold` unless wiring full tile enrichment.
- Do not list unrelated Insider integration tests when unit tests on the adapter suffice.

## Choose the API: `getBenefitsByBrand` vs `getBenefitsByBrandExtended`

Default to the **lighter** call. `getBenefitsByBrandExtended` issues **two** data-loader/RPC
paths internally (`getDetailedFreeShippingReasons` + `getApplicableMembershipBenefit`).
Avoid it on **critical user-journey paths** (hot search, cart, checkout tiles) unless you
need something only the extended call provides.

### Use `getBenefitsByBrand` or `getBenefitsByBrands` when

You only need **membership benefit types** (`ApplicableMembershipBenefits`): free shipping
flags, discount types, `minimumOrderAmount` at the membership level, etc.

**With wire protos:**

```kotlin
insiderBenefitService.getBenefitsByBrand(
    retailer = retailer,
    brands = brands,
)
```

**With lightweight DTOs** (preferred in most services):

```kotlin
insiderBenefitService.getBenefitsByBrands(
    retailer = InsiderBenefitServiceRetailer.fromRetailer(retailer),
    brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
    modelOverrides = null,
)
```

Use this for badges that only check `hasAnyFreeShipping()`, `hasThresholdFreeShipping()`,
or read `minimumOrderAmount` from `ApplicableMembershipBenefits` without needing
`DetailedFreeShippingReason`.

### Use `getBenefitsByBrandExtended` when

You need any of:

- `InsiderBrandBenefits.detailedFreeShippingReason` (Insider `INSIDER_*` reason + threshold
  detail on the brand)
- `considerEligibleAsActive` — see KDoc on `getBenefitsByBrandExtended` in
  `CoreInsiderBenefitService.kt` (upsell preview vs default member behavior)
- `modelOverrides` (`InsiderBrandCoverageModelOverrides`)
- The built-in **eligibility short-circuit** (returns empty when retailer is neither
  active/trialing nor Insider-eligible)

```kotlin
insiderBenefitService.getBenefitsByBrandExtended(
    retailer = InsiderBenefitServiceRetailer.fromRetailer(retailer),
    brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
    considerEligibleAsActive = false,
)
```

Many existing surfaces (carts, layout, search loaders, orders, CRM) use extended today.
**Do not copy that by default** on new hot paths — migrate to `getBenefitsByBrands` when
detailed reasons are unused.

| Need                                                                                  | Method                                          |
| ------------------------------------------------------------------------------------- | ----------------------------------------------- |
| Membership benefits only                                                              | `getBenefitsByBrand` / `getBenefitsByBrands`    |
| `InsiderBrandBenefits`: `DetailedFreeShippingReason` + `ApplicableMembershipBenefits` | `getBenefitsByBrandExtended`                    |
| Boolean eligible for Insider FS                                                       | `areBrandsEligibleForFreeShipping`              |
| Specific `INSIDER_*` reason map                                                       | `getBrandsEligibleForInsiderFreeShippingReason` |
| Winning FS vs brand promos                                                            | `FreeShippingService` (not extended alone)      |

## Simple Eligibility and Thresholds

**Booleans by brand:**

```kotlin
insiderBenefitService.areBrandsEligibleForFreeShipping(
    retailer = insiderRetailer,
    brandTokens = brandTokens,
)
```

**Insider-only threshold** (when using extended, or from `ApplicableMembershipBenefits` on
the lighter call):

- `applicableMembershipBenefits.minimumOrderAmount`
- `detailedFreeShippingReason.minimumOrderAmount` (extended only)
- `com.faire.core.protos.hasThresholdFreeShipping()` / `hasAnyFreeShipping()`

## FreeShippingService (precedence, not raw Insider)

When the surface must show which free-shipping offer **wins** (Insider vs brand promo vs
guaranteed threshold), use `FreeShippingService` — do not compare thresholds in a presenter.

- `getFreeShippingReason` / `getFreeShippingReasonForAmount`
- `getBulkFreeShippingReasonsForAmounts`
- `getFreeShippingReasonAndUpsell`

If implementing `FreeShippingService.DataLoader`, only call `getBenefitsByBrandExtended` in
`getBrandInsiderBenefits` when detailed reasons are required; otherwise use `getBenefitsByBrands`.
See `insider-connect-core-benefits` for the loader module setup.

## Convert Inputs

When wire `Retailer` / `Brand` exist:

```kotlin
val insiderRetailer = InsiderBenefitServiceRetailer.fromRetailer(retailer)
val insiderBrands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) }
```

`ActionScopedOptional<InsiderBenefitServiceRetailer>` exists in search/layout for
session-only paths — not the default when wire `Retailer` is already loaded.

Without wire `Retailer`, reuse `InsiderBenefitServiceRetailer.fromSession(...)` or build the
DTO from session fields (token, membership state, countries).

## Implementation Pattern

Inject `CoreInsiderBenefitService` via **constructor** on the owning class. **Never pass
injectable services as method parameters.**

```kotlin
internal class ProductTileInsiderBenefitsLoader @Inject constructor(
    private val insiderBenefitService: CoreInsiderBenefitService,
) {
    fun loadMembershipBenefits(
        retailer: Retailer,
        brands: Collection<Brand>,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        return insiderBenefitService.getBenefitsByBrand(retailer, brands)
    }

    fun loadWithDetailedReasons(
        retailer: Retailer,
        brands: Collection<Brand>,
    ): Map<Token<BRAND>, InsiderBrandBenefits> {
        return insiderBenefitService.getBenefitsByBrandExtended(
            retailer = InsiderBenefitServiceRetailer.fromRetailer(retailer),
            brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
            considerEligibleAsActive = false,
        )
    }
}
```

A dedicated loader class and a private method on an existing `@Inject` service are both
fine. Batch by brand set; avoid per-tile RPC patterns.

## Testing

Mock or fake `CoreInsiderBenefitService` at the consumer boundary.

- Stub `getBenefitsByBrand` / `getBenefitsByBrands` when testing membership-only UI.
- Stub `getBenefitsByBrandExtended` only when the code under test reads
  `detailedFreeShippingReason`.
- Cover empty maps (hide Insider UI), threshold vs unconditional, and `considerEligibleAsActive`
  when the code path sets it.

For **module wiring** tests, use `insider-connect-core-benefits` guidance
(`TestReplicatedInsiderFreeShippingCheckerModule`). Do not seed pipeline state in surface
tests.

## Quick Checklist

- Is the code in **Retailers service**? If yes, stop — wrong skill.
- Is this **wiring a new service**? Use `insider-connect-core-benefits`.
- Can `getBenefitsByBrand` / `getBenefitsByBrands` answer the question? Prefer it on hot paths.
- Is `getBenefitsByBrandExtended` required for detailed reasons, overrides, or eligibility
  short-circuit?
- Constructor-injected, batched, lean mapping?
- Tests mock the same method the production code calls?

---
name: insider-connect-core-benefits
description: >
  Use this skill when adding Insider benefit support to a new or existing non-Retailers
  backend service — Guice module installation, dependency wiring, and CoreInsiderBenefitService
  integration. Trigger when users say "wire CoreInsiderBenefitService", "install Insider modules",
  "add Insider client bindings", "set up Insider dependencies", or "integrate Insider benefits"
  — even if they don't say "wiring". Do not use for Retailers service work, benefit computation,
  or display logic alone; pair with insider-benefit-utilization for API and query choices.
metadata:
  product_area: INSIDER
  id: b181ed08-2faa-4d93-8828-a9bde9af4380
  version: 4
---

# Connect CoreInsiderBenefitService to a Service

Use this skill when adding Insider benefit support to a new or existing **non-Retailers**
backend service. This covers Guice module installation, dependency wiring, and service
integration so `CoreInsiderBenefitService` can resolve benefits over RPC.

For which service methods to call and how to map results into UI, read
`insider-benefit-utilization` first.

## Do Not Use For

- **`retailers` service** or `retailers-insider` — Insider benefits are **implemented** there.
  That is foundational/infra ownership, not product-surface consumption. Stop and redirect.
- Tasks that only need to **query or display** benefits in an already-wired service — use
  `insider-benefit-utilization` instead.
- Changing how benefits are granted, pipeline rules, or model coverage.

## Wiring Checklist

1. **Gradle** — Add dependencies matching sibling services (`core-insider`,
   `core-insider-api`, and protos as needed). Copy from `layout`, `search`, or `carts`
   `build.gradle.kts` rather than guessing module names.

2. **`InsiderCoreModule`** — Binds the public `CoreInsiderBenefitService` interface
   (`FallbackInsiderBenefitService` → `RealCoreInsiderBenefitService`).

3. **`InsiderDataLoaderErrorStrategy`** — Choose before installing the client module:
   - `THROW` (default) — RPC/circuit-breaker failure fails the request. Layout/CRM often use this.
   - `RETURN_EMPTY` — Missing Insider data returns empty maps; Insider UI hides. Search and
     Carts use this for non-critical paths.

4. **`ClientInsiderFreeShippingCheckerModule(config.faire_api, InsiderDataLoaderErrorStrategy.RETURN_EMPTY)`**
   — Required in every non-Retailers consumer. Pass your service config for the first
   argument (see layout/search/carts modules). Use the strategy chosen in step 3 (example
   shows `RETURN_EMPTY`). `InsiderCoreModule` alone is not enough: this module binds
   `ClientCoreInsiderBenefitsServiceDataLoader`, which fetches benefits from the retailers
   service over RPC (circuit breaker + cache-invalidation consumers included).

5. **`InsiderCoreContentModule`** — Install only when the surface uses
   `CoreInsiderBrandLabelBuilder` or other Insider content/copy helpers.

6. **Action-scoped retailer binding (optional)** — Only when the service has no wire
   `Retailer` available and must resolve retailer from session context. Add
   `ActionScopedOptional<Retailer>` binding only if your service already has an established
   session provider (as in search/layout). If wire `Retailer` is available, use
   `InsiderBenefitServiceRetailer.fromRetailer(retailer)` at the call site instead.

7. **`FreeShippingService` (optional)** — When the surface needs promo-aware free-shipping
   dedup (product tiles, etc.):
   - Bind `FreeShippingService` → `RealFreeShippingService`
   - Implement `FreeShippingService.DataLoader` in the owning service
   - In `getBrandInsiderBenefits`, call `getBenefitsByBrandExtended` only if detailed
     reasons are required; otherwise prefer `getBenefitsByBrands` (see utilization skill)

## Reference Modules

| Service | Entry module                      |
| ------- | --------------------------------- |
| Layout  | `layout/LayoutInsiderModule.kt`   |
| Search  | `search/SearchAppCommonModule.kt` |
| Carts   | `carts/CartsAppCommonModule.kt`   |
| CRM     | `crm/CrmAppCommonModule.kt`       |

## FreeShippingService.DataLoader Shape

```kotlin
internal class MyServiceFreeShippingServiceDataLoader @Inject constructor(
    private val insiderBenefitService: CoreInsiderBenefitService,
) : FreeShippingService.DataLoader {
    override fun getBrandInsiderBenefits(
        retailer: Retailer,
        brands: Set<Brand>,
    ): Map<Token<BRAND>, InsiderBrandBenefits?> {
        return insiderBenefitService.getBenefitsByBrandExtended(
            retailer = InsiderBenefitServiceRetailer.fromRetailer(retailer),
            brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
            considerEligibleAsActive = false,
        )
    }

    override fun getFreeShippingThresholdMinAmount(
        retailer: Retailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FaireMoney?> = mapOf() // or real thresholds if needed
}
```

Use `getBenefitsByBrandExtended` (as in the example above) when `FreeShippingService` needs
detailed free-shipping reasons. For loaders that only need membership benefit types, prefer
`getBenefitsByBrands` returning `ApplicableMembershipBenefits` — consult
`insider-benefit-utilization` for API selection guidance and performance tradeoffs between
these methods.

## Testing Wiring

**Integration / app tests** (verify modules resolve):

```kotlin
install(TestReplicatedInsiderFreeShippingCheckerModule)
// overrides ClientInsiderFreeShippingCheckerModule with FakeInsiderFreeShippingCheckerServiceApi
```

Configure the fake API to return expected benefit payloads. Do not call
`RetailersInsiderBenefitService` or pipeline classes from consumer-service tests.

**Unit tests** on display logic — mock `CoreInsiderBenefitService` directly; wiring tests
are only needed when validating Guice module graphs.

## After Wiring

Return to `insider-benefit-utilization` for API selection (`getBenefitsByBrand` vs
`getBenefitsByBrandExtended`), batching, injection style, and lean response mapping.

# Product Experimentation — Decoration

Decoration is where suggestions and experiment assignments are combined. Every product surface uses the `ProductExperimentationDecorator` interface (or its static `applySuggestions()` helper) to modify product content based on the retailer's active experiments.

## Decorator Pattern

Decorators are thin, surface-specific adapters. Each decorator has exactly four responsibilities:

1. **Extract** — Pull the surface-specific data needed for content adjustment (product tokens, current images, entity-specific fields) from the surface's business entity
2. **Delegate** — Call the shared, surface-agnostic code: `ListingQualityProductExperimentation` for experiment status, and `ProductExperimentationDecorator.applySuggestions()` for image resolution
3. **Write back** — Apply the result to the business entity and return it to the caller
4. **Record metrics** — Call `ListingQualityProductDecorationMetrics.record(count, ENTITY.withValue("surface_name"))` after decoration. Every decorator must do this; omitting it silently drops observability for the surface.

Decorators should **not** contain experimentation logic, image-selection logic, or suggestion-fetching logic. If a decorator is doing more than extract/delegate/write-back, the extra logic likely belongs in the shared layer.

## `applySuggestions()` Logic

The core image selection logic in `ProductExperimentationDecorator.applySuggestions()`:

1. **Filter by experiment**: `HeroImageSuggestion.selectByExperiment(experiment)` nulls out any model version not in the retailer's enabled set. If neither HIS nor FOCUS is enabled, the original image is returned unchanged.
2. **Select the result image**:
   - HIS enabled + suggested image exists → use the suggested image (image swap)
   - Only FOCUS enabled + focus image matches current image → use the focus image (same image, different crop)
   - Otherwise → fall back to the current image
3. **Apply focus crop**: The selected image has focus crop hints applied via `applyFocus()`, using the FOCUS model version if enabled. Supports both standard (1:1) and 3:4 vertical crops.

**File:** `core/core-product-listing-quality/core-product-listing-quality-api/src/main/kotlin/com/faire/product_listing_quality/suggestion/ProductExperimentationDecorator.kt`

## `SuggestionResolution` contract

`SuggestionResolution` is candidate-only. `resolveHero()`, `resolveEnrichedImages()`, `resolveTitle()`,
`resolveMarkdownDescription()`, and `resolvePdpSections()` return candidate decisions; applying content remains the
decorator's responsibility. The public image, title, and markdown helpers resolve internally and return applied values.

- Image resolution walks `ImageSuggestionKind` in declaration order and may mark both FOCUS and HIS
  `RENDERED` / `APPLIED` when their treatments compose.
- `USE_SUGGESTION_RESOLVER_IMAGE_DECORATION_260922` gates `ListingQualityImageSuggestionResolver`: hero, FOCUS
  crops, and PIE enriched images, for both decoration and assignment.
- `USE_SUGGESTION_RESOLVER_TEXT_DECORATION_260922` gates `ListingQualityTextSuggestionResolver`: title, markdown,
  and PDP sections, independently of the image toggle. It does not affect PIE.
- Plain-description overlap remains on its surface-specific non-image path.
- Pass the `ApplicableProductContentSuggestion` overload of `applySuggestions()` whenever the surface already
  filtered its suggestion. The raw overload applies hero-only filtering and carries dropped Pincer
  candidates without evaluating markdown applicability.

## Two Decoration Patterns

Each decorator's caller uses one of two patterns:

| Pattern                          | Method Used                    | Records Assignment? | When to Use                                                                                              |
| -------------------------------- | ------------------------------ | ------------------- | -------------------------------------------------------------------------------------------------------- |
| `decorate()`                     | `getAllExperiments()`          | No (read-only)      | Frontend handles assignment, or a separate producer does (e.g., `SettingsToAssignOnProductViewProducer`) |
| `decorateAndAssignExperiments()` | `assignAndGetAllExperiments()` | Yes (server-side)   | Backend must record that the retailer saw experimental content                                           |

## Business Rules

### `removeHisForMultipleOptions()`

Transactional surfaces (orders, help center, retailer insights) call `ProductContentSuggestion.removeHisForMultipleOptions()` before passing suggestions to `applySuggestions()`. This suppresses HIS image swaps for products with multiple options (e.g., colors, sizes) because showing a different hero image on a transactional surface where the retailer already selected a specific option would be confusing.

- **Applies to:** transactional surfaces — carts (#2), orders (#3), help center (#6), retailer insights (#5), invoices (#8)
- **Does not apply to:** discovery surfaces — search (#4), brand page (#4), PDP (#1), product tiles (#7)
- **Logic:** `supplement?.optionCount != 1 && heroImage?.hisModelVersion != null` — clears the HIS model version so `selectByExperiment()` won't match it. Note that `null` optionCount (unknown) also triggers suppression. FOCUS crop is **not** suppressed.
- **New transactional decorators must call this.** Omitting it means multi-option products will show swapped hero images on surfaces where the original image is expected.
- **Option-image items skip hero decoration entirely.** When an item already displays a selected option's image (cart option image, `productOptionImage` on orders, invoices, and help center), the decorator skips both HIS and FOCUS for that item and still applies title decoration. Any new transactional decorator must apply the same skip, or a hero crop written for the option's image token can render over it.

**File:** `core/core-product-listing-quality/core-product-listing-quality-api/src/main/kotlin/com/faire/product_listing_quality/suggestion/ProductContentSuggestion.kt`

## Decorator Implementations

There are 8 implementations of `ProductExperimentationDecorator`:

| #   | Decorator                                        | Project                        | Decorates                              | Caller(s)                                                                                                                       | API Endpoint(s)                                                 | Pattern                                                                |
| --- | ------------------------------------------------ | ------------------------------ | -------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------- | ---------------------------------------------------------------------- |
| 1   | `PdpProductExperimentationDecorator`             | `backend-product-details-page` | `PdpProduct`                           | `ProductPageResponseProducer`                                                                                                   | `GET /api/v2/product/{product_token}`                           | `decorate()`                                                           |
| 2   | `CartProductExperimentationDecorator`            | `carts`                        | `CartItemV2`                           | `CartItemV2Producer`                                                                                                            | `GET /api/v2/carts/{cartToken}`                                 | `decorate()`                                                           |
| 3   | `ProductExperimentationOrderDecorator`           | `backend-orders`               | `BrandOrderData.ItemData`, `OrderItem` | `OrderDetailServiceV2`, `BrandOrderGroupService`, `RealListOrdersByBrandOrderService`, `OrdersResponseExperimentationDecorator` | Order detail and list endpoints, `GET /api/order/{order_token}` | `decorateAndAssignExperiments()` and `decorate()` / `decorateOrders()` |
| 4   | `EnrichmentProductExperimentationDecorator`      | `core-enrichment`              | `EnrichmentProduct`                    | `RpcEnrichmentProductProducer` (layout), `EnrichmentProductProducer` (search, core)                                             | All `/api/v3/layout/`_, search, backend `/api/layout/_`         | `decorate()`                                                           |
| 5   | `RetailerInsightProductExperimentationDecorator` | `backend-retailers`            | `InsightTile.ProductData`              | `RetailerBrandInsightsConverter`                                                                                                | `GET /api/insights`, `GET /api/insights/updates`                | `decorateAndAssignExperiments()`                                       |
| 6   | `ProductExperimentationHelpCenterDecorator`      | `backend-help-center`          | `ChatBotApiService.ItemData`           | `ChatBotBrandOrderDataBuilder`                                                                                                  | `POST /api/help-center/chat-bot/*`                              | `decorateAndAssignExperiments()`                                       |
| 7   | `ProductTileProductExperimentationDecorator`     | `core-enrichment`              | `LeanProductTile`                      | `RealRetailerProductBasedCollectionReadService`                                                                                 | `/api/product-based-collections/{token}/retailer`               | `decorate()`                                                           |
| 8   | `ProductExperimentationInvoiceDecorator`         | `backend-orders-invoices`      | Invoice order items                    | `RealInvoicesService`                                                                                                           | Invoice endpoints                                               | `decorate()`                                                           |

## Key Decorators

### #4 EnrichmentProductExperimentationDecorator (Shared)

The most widely used decorator. Covers all `/api/v3/layout/*` endpoints, search, and backend layout. Operates on `EnrichmentProduct` entities — decoration happens at the enrichment level, before `LeanProductTileProducer` builds the final tile proto.

Uses `decorate()` with `getAllExperiments()` (read-only). Experiment assignment for tile surfaces is handled separately by `SettingsToAssignOnProductViewProducer`, which populates `settingsToAssignOnView` on each `LeanProductTile`.

Tile assign-on-view and decoration both consume `ApplicableProductContentSuggestion` from `ApplicableProductContentSuggestionsProducer`, which sits after bandit merge. That node maps each suggestion with `ProductContentSuggestion.filter` and a per-product `SuggestionApplicabilityContext`. `currentPlaintextDescription` is always null (tiles do not load localized copy), so markdown is dropped the same way as on PDP when the current plaintext is missing. The node filters with `recordMetrics = false` so tile traffic stays out of `MarkdownDescriptionOutcomeMetric`, which tracks the PDP read path. `currentImage` is the bandit baseline from `ProductImageCandidateSet` when that product has one. `toVertical` and `isVerticalInCatNav` come from `ProductTileImageOrientationDetail` and `@IsVerticalInCatNav` when the surface already produces them.

`EnrichmentProductExperimentationDecorator` must pass that Applicable map into `ProductExperimentationDecorator.applyHeroSuggestion(applicableSuggestion = ...)`. Unwrapping to `ProductContentSuggestion` first discards `droppedCandidates` and uses the raw hero overload, which can re-apply Pincer the hop already marked ineligible. Title still reads `applicableSuggestion.suggestion` because `applyTitleSuggestion` has no Applicable overload.

Callers:

- `RpcEnrichmentProductProducer` (layout Misk service) — all 18 `/api/v3/layout/*` endpoints
- `EnrichmentProductProducer` (search) — brand page, search, cat-nav endpoints
- `EnrichmentProductProducer` (core-enrichment) — backend layout `/api/layout/*` endpoints

**File:** `core/core-enrichment/src/main/kotlin/com/faire/enrichment/products/listing_quality/suggestion/EnrichmentProductExperimentationDecorator.kt`

### #1 PdpProductExperimentationDecorator

Also handles description decoration on PDP (in addition to image experiments).

Its last step keeps option copies of gallery photos in sync: every option image whose URL matches a gallery image takes that gallery image's `optimizedUrl` and crop tags (`PdpProduct.withOptionImageCropsFromGallery`, which maps each option through `ProductOption.withOptionImageCropsFromGallery`). Web PDP clients put the selected option's images first and dedupe by URL, so an option copy that kept its own crop would hide the decorated hero (for example a FOCUS crop). Keep this sync in the decorator, not in the PDP response producers, so every caller of the decorator gets matching copies.

PDP assign-on-view and decoration both consume `ApplicableProductContentSuggestion` from `PdpApplicableProductContentSuggestionsProducer`. That node sits after bandit merge (`ProductContentSuggestion`) and forwards only applicable suggestions. Do not call `getCurrentExperiments()` from the fetched or bandit-merged suggestion, or a parse failure can still emit a setting.

Layout has lockstep copies of leftover PDP listing-quality producers under `layout/src/main/kotlin/com/faire/product_detail_page/producers/` (and matching tests). Copy leftover PDP producer or test changes into Layout when the counterpart exists. Do not create missing Layout ports — `PdpProductExperimentationDecorator` has not been extracted yet.

Skip outcomes (`STALE`, `LANGUAGE_MISMATCH`, `MISSING_SOURCE`, `INVALID`) are recorded on `MarkdownDescriptionOutcomeMetric` only in `MarkdownDescriptionApplicability.isApplicable`, because that hop strips markdown the decorator never sees. `applyMarkdownDescriptionSuggestion` only checks that the markdown model version is enabled; it does not re-run freshness or locale matching. `APPLIED` is recorded in `PdpProductExperimentationDecorator` when treatment copy is rendered.

**File:** `backend/backend-product-details-page/src/main/kotlin/com/faire/pdp/producers/product_listing_quality_suggestion/PdpProductExperimentationDecorator.kt`

## Non-Decorator Path

One surface applies hero image suggestions without using `ProductExperimentationDecorator`:

| Surface                            | Mechanism                                                                 | File                                                                        |
| ---------------------------------- | ------------------------------------------------------------------------- | --------------------------------------------------------------------------- |
| Featured brand tiles (search page) | `BrandTilesRelatedToSearchFetcher` uses `HeroImageExperimentation` inline | `search/src/main/kotlin/.../enrichment/BrandTilesRelatedToSearchFetcher.kt` |

This path uses `HeroImageExperimentation.isHeroImageExperimentEnabledAndRecordAssignment()` directly rather than going through `ListingQualityProductExperimentation`. This is a legacy path that bypasses the decorator system.

## Experiment Assignment on Tile Surfaces

For surfaces that return product tiles (search, brand page, category navigation, etc.), experiment assignment is handled by `SettingsToAssignOnProductViewProducer`:

- Populates `settingsToAssignOnView` on each `LeanProductTile`
- The frontend reads these settings and records assignment client-side
- This is why the `EnrichmentProductExperimentationDecorator` uses `decorate()` (read-only) rather than `decorateAndAssignExperiments()`

**File:** `core/core-enrichment/src/main/kotlin/com/faire/enrichment/products/producers/SettingsToAssignOnProductViewProducer.kt`

## Common Pitfalls

- **FOCUS URL mismatch (silent crop skip):** `applySuggestions()` checks `focusImage.url == currentImage?.url`. If the FOCUS suggestion's URL doesn't match the current hero image URL, the crop is silently skipped and the original image is returned unchanged. In tests, always use `url = heroImage.url!!` when creating a CROP suggestion — never `randomImageUrl()`.
- **Double assignment on tile surfaces:** Don't use `decorateAndAssignExperiments()` on a surface that already has `SettingsToAssignOnProductViewProducer` populating `settingsToAssignOnView`. This records assignment twice — once server-side and once client-side — corrupting experiment metrics.
- **Missing `removeHisForMultipleOptions()`:** New transactional-surface decorators must call this before `applySuggestions()`. Omitting it shows swapped hero images for multi-option products, which is incorrect on surfaces where the retailer has already committed to a specific product variant.
- **Missing metrics:** Forgetting `ListingQualityProductDecorationMetrics.record(...)` means the surface won't appear in decoration dashboards. Every decorator must record metrics after decoration.

## Review Rules

When reviewing changes to decorators or surface wiring:

- [ ] No inline experimentation logic — all surfaces use `ProductExperimentationDecorator` implementations
- [ ] Decorator uses the correct pattern: `decorate()` for frontend-assigned surfaces, `decorateAndAssignExperiments()` for server-assigned
- [ ] `applySuggestions()` fallback: original image returned when no experiment is enabled
- [ ] Tile surfaces populate `settingsToAssignOnView` via `SettingsToAssignOnProductViewProducer`
- [ ] Non-tile surfaces that call `decorateAndAssignExperiments()` record assignment server-side
- [ ] Logged-out users do not get experiment assignments
- [ ] Transactional-surface decorators call `removeHisForMultipleOptions()` before `applySuggestions()`
- [ ] Decorator records metrics via `ListingQualityProductDecorationMetrics.record(...)`
- [ ] Leftover PDP listing-quality producer or test edits are dual-written to `layout/.../product_detail_page/producers/` when the counterpart file exists; skip when it does not

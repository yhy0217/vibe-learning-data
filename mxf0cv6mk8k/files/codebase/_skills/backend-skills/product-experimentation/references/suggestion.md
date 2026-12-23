# Product Experimentation — Suggestion

A suggestion is pre-computed alternative content for a product. Suggestions are product-level data — they exist independently of any retailer and are usually computed offline by the suggestion pipeline.

## Three Suggestion Types

Currently we have 3 suggestion types:

| Type                           | What it produces                                                            | Model Version Example           |
| ------------------------------ | --------------------------------------------------------------------------- | ------------------------------- |
| **HIS (Hero Image Selection)** | A different image to swap in as the hero                                    | `HIS_V5_FINE`, `HIS_V5_BAD`     |
| **FOCUS**                      | Crop/zoom/background transform applied to the current hero image via Fastly | `FOCUS_V2`, `FOCUS_V2_ZOOM_OUT` |
| **Description**                | Reformatted product description                                             | `DESCRIPTION_FORMATTING_V1`     |

## `ListingQualitySuggestionFetcher`

Interface for retrieving suggestions.

```kotlin
fun getSuggestions(
    productTokens: List<Token<PRODUCT>>,
    suggestionTypes: Set<ContentSuggestionType>,
): Map<Token<PRODUCT>, ProductContentSuggestion>
```

**File:** `core/core-product-listing-quality/core-product-listing-quality-api/src/main/kotlin/com/faire/product_listing_quality/suggestion/ListingQualitySuggestionFetcher.kt`

## `ProductContentSuggestion`

Bundles all suggestion types for a single product:

```text
ProductContentSuggestion
├── HeroImageSuggestion
│   ├── image           — the candidate swap image (for HIS)
│   ├── focusImage      — the candidate focus image (for FOCUS, may be same as current hero)
│   ├── hisModelVersion — which HIS model produced this suggestion
│   └── focusModelVersion — which FOCUS model produced this suggestion
├── description         — optional description suggestion
└── Supplement
    └── optionCount     — metadata used to gate single-option-only experiments
```

**File:** `core/core-product-listing-quality/core-product-listing-quality-api/src/main/kotlin/com/faire/product_listing_quality/suggestion/ProductContentSuggestion.kt`

## HIS vs. FOCUS Suggestions

### HIS (SWAP)

A HIS suggestion recommends a **different image** as the hero. The suggested image is a different product image (e.g., a PRODUCT-type image replacing the current HERO-type image).

- `HeroImageSuggestion.image` is set to the suggested image
- `HeroImageSuggestion.hisModelVersion` identifies the model
- At decoration time: if the retailer is bucketed into this HIS experiment, the hero image is **swapped** to the suggested image

### FOCUS (CROP)

A FOCUS suggestion recommends a **crop/transform** of an image using Fastly image processing. The suggested image is typically the same as the current hero (or the post-swap image if HIS is also active).

- `HeroImageSuggestion.focusImage` is set to the image to crop
- `HeroImageSuggestion.focusModelVersion` identifies the model
- Fastly parameters are stored as image tags (`FastlyImageParams`)
- At decoration time: if the retailer is bucketed into this FOCUS experiment, the image's `optimizedUrl` is built with the Fastly parameters

### Fastly Image Parameters

FOCUS suggestions use `FastlyImageParams` to define the crop:

```kotlin
FastlyImageParams(
    preCrop = "776,776,x0,y0,safe",       // crop dimensions
    canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",  // canvas sizing
    bgColor = "FFFFFF",                    // background color fill
)
```

These parameters are stored as tags on the image via `.withModelVersion(modelVersion).toTag(FastlyImageParams.Type.XP_FASTLY_1X1)`. At decoration time, `applyFocus()` reads the tags and builds the `optimizedUrl` with the corresponding Fastly query parameters (`precrop=`, `canvas=`, `bg-color=`).

Both standard (1:1) and vertical (3:4) crop types are supported.

## `HeroImageSuggestion.selectByExperiment()`

Filters a suggestion to only the model versions active in the retailer's experiment set. If neither HIS nor FOCUS model version matches an enabled experiment, the suggestion is effectively ignored and the original image is returned.

**Note:** This is an extension function defined in `ProductExperimentationDecorator.kt`, not in `ProductContentSuggestion.kt`.

**File:** `core/core-product-listing-quality/core-product-listing-quality-api/src/main/kotlin/com/faire/product_listing_quality/suggestion/ProductExperimentationDecorator.kt`

## Review Rules

When reviewing changes to the suggestion pipeline:

- [ ] **Assignment impact**: The suggestions returned by the fetcher directly gate experiment assignment — model versions are extracted from the fetched suggestions and used to filter which experiments are evaluated. This affects **two paths**:
  - **Server-side assignment** — `assignAndGetAllExperiments()` filters its experiment maps to only model versions present in the fetched suggestions, then records the assignment. Used by surface decorators (orders, help center, retailer insights).
  - **Frontend assignment** — `getCurrentExperiments()` uses the same filtering to determine which experiment settings to send to the client as assign-on-view settings. `SettingsToAssignOnProductViewProducer` (product tiles) and `ProductPageSettingsToAssignOnViewProducer` (PDP) both derive the settings list from the suggestion's model versions. If a model version is missing from the suggestions, the setting is omitted and the frontend never assigns the retailer.
  - In both paths, if a suggestion fetcher change causes a model version to stop appearing (e.g., filtering logic change, data source issue, new guard clause), the corresponding experiment will silently never be evaluated or assigned, even if the setting is enabled. Exercise extra caution when modifying fetcher behavior, query logic, or filtering conditions.
- [ ] **No gating on enabled experiments**: A fetcher must not skip loading suggestions because `getAllExperiments()?.hasNoEnabledExperiments()` is true. Control retailers have no enabled model versions, so that guard returns no suggestions for them, no model versions reach `getCurrentExperiments()` or `assignAndGetAllExperiments()`, and control retailers are never assigned. Skipping only when there is no retailer session (null status) is fine.
- [ ] Suggestions are tagged with the correct `ModelVersion`
- [ ] For FOCUS suggestions, Fastly params include `preCrop`, `canvas`, `bgColor`
- [ ] For HIS suggestions, the suggested image is a different image than the current hero
- [ ] For FOCUS suggestions, the focus image URL matches the image that will be the hero at display time (if HIS is also active, this means the post-swap image)

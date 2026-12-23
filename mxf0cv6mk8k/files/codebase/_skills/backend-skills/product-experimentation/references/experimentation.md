# Product Experimentation — Experimentation

Experimentation is the retailer-level layer that controls which product content suggestions are active. Each experiment is an `ExperimentSetting` that buckets retailers, mapped to a `ModelVersion` that identifies which suggestions to apply.

## `ListingQualityProductExperimentation`

Central orchestrator. Maintains maps from experiment settings to model versions. There are nine maps; check `ListingQualityProductExperimentation.kt` for the current settings in each:

| Field                   | Map                                                                                  |
| ----------------------- | ------------------------------------------------------------------------------------ |
| HIS                     | `HIS_XP_MODEL_VERSION_MAP`                                                           |
| FOCUS (hero)            | `FOCUS_XP_MODEL_VERSION_MAP`                                                         |
| Non-hero FOCUS          | `NON_HERO_FOCUS_XP_MODEL_VERSION_MAP`                                                |
| Description             | `DESCRIPTION_XP_MODEL_VERSION_MAP` (empty on main; do not use for markdown launches) |
| Description replacement | `DESCRIPTION_REPLACEMENT_XP_MODEL_VERSION_MAP`                                       |
| PDP sections            | `PDP_SECTIONS_XP_MODEL_VERSION_MAP`                                                  |
| Title                   | `TITLE_XP_MODEL_VERSION_MAP`                                                         |
| Image replacement       | `IMAGE_REPLACEMENT_XP_MODEL_VERSION_MAP`                                             |
| Enriched images (PIE)   | `ENRICHED_IMAGES_XP_MODEL_VERSION_MAP`                                               |

**File:** `core/core-product-listing-quality/core-product-listing-quality-settings/src/main/kotlin/com/faire/product_listing_quality/ListingQualityProductExperimentation.kt`

FSL for these experiments lives in `CoreProductListingQualitySettingsConfigurationModule.kt`:

**File:** `core/core-product-listing-quality/core-product-listing-quality-settings/src/settingsValues/kotlin/com/faire/product_listing_quality/CoreProductListingQualitySettingsConfigurationModule.kt`

A data scientist launching a new model version should follow [launch-ds.md](launch-ds.md), not the Create route. That launch writes the setting, the FSL block at 0% traffic, the map line, a proto enum value when the version is new, an image replacement behaviour line, and the datascience field registry line.

`IMAGE_REPLACEMENT_XP_MODEL_VERSION_MAP` order is apply priority. Each of its versions also needs a line in `ImageReplacementPriority.BEHAVIORS` (`core-product-listing-quality-api`) at the same position, which picks the version's `ImageReplacementBehavior`. `ImageReplacementPriorityTest` enforces that the two orders agree.

## Assignment Methods

Two methods for checking experiment status:

| Method                                      | Records assignment? | Use when                                                                                                 |
| ------------------------------------------- | ------------------- | -------------------------------------------------------------------------------------------------------- |
| `getAllExperiments()`                       | No (read-only)      | Frontend handles assignment, or a separate producer does (e.g., `SettingsToAssignOnProductViewProducer`) |
| `assignAndGetAllExperiments(modelVersions)` | Yes (server-side)   | Backend must record that the retailer saw experimental content                                           |

Both return an `ExperimentationStatus` — a data class listing which experiment model versions are enabled for a given retailer.

## `ExperimentationStatus`

```kotlin
data class ExperimentationStatus(
    val retailerToken: Token<RETAILER>?,
    val enabledHisModelVersions: List<ModelVersion>,
    val enabledFocusModelVersions: List<ModelVersion>,
    val enabledNonHeroFocusModelVersions: List<ModelVersion> = listOf(),
    val enabledDescriptionModelVersions: List<DescriptionRecommendation.ModelVersion> = listOf(),
    val enabledTitleModelVersions: List<TitleRecommendation.ModelVersion> = listOf(),
    val enabledHigherResReplacementModelVersions: List<HigherResReplacementRecommendation.ModelVersion> = listOf(),
    val enabledEnrichedImagesModelVersions: List<EnrichedImagesRecommendation.ModelVersion> = listOf(),
    val enabledMarkdownDescriptionModelVersions: List<MarkdownDescriptionRecommendation.ModelVersion> = listOf(),
    val enabledPdpSectionsModelVersions: List<PdpSectionsRecommendation.ModelVersion> = listOf(),
)
```

The class also has decoration-path flags (`useSuggestionResolverImageDecoration`, `useSuggestionResolverTextDecoration`, `useAppliedSuggestionRecording`). Check `ExperimentationStatus.kt` when those matter.

When all lists are empty (`hasNoEnabledExperiments()` returns true), no experiments are active and the original product content is shown unchanged.

## `CoreProductListingQualitySettings`

All experiment settings are defined here.

**File:** `core/core-product-listing-quality/core-product-listing-quality-settings/src/main/kotlin/com/faire/settings/CoreProductListingQualitySettings.kt`

## Adding a New Experiment

For a data scientist launch PR (new model version on an existing field), follow [launch-ds.md](launch-ds.md) instead of this section. That path includes `defaultTestValue`, `exposeToPages`, `recordAccessInActionMetadata`, and FSL at 0%.

### 1. Define the Experiment Setting

Create a new `ExperimentSetting` in `CoreProductListingQualitySettings`. Copy a live setting on main (title V4 is the template in [launch-ds.md](launch-ds.md)). Do not omit `defaultTestValue` or `exposeToPages`.

### 2. Register the Setting → Model Version Mapping

Add an entry to the field's map in `ListingQualityProductExperimentation.Companion` (see the nine-map table above).

```kotlin
private val HIS_XP_MODEL_VERSION_MAP = mapOf(
    // ... existing entries ...
    CoreProductListingQualitySettings.MY_NEW_EXPERIMENT_ENABLED_YYMMDD
        to HeroImageRecommendation.ModelVersion.MY_NEW_VERSION,
)
```

### 3. Produce Suggestions

Ensure the suggestion pipeline produces `ProductContentSuggestion` entries tagged with the new model version:

- Add the model version to the `HeroImageRecommendation.ModelVersion` enum (in the proto) if it doesn't exist
- Add / Update the suggestion generation pipeline to produce entries with the new version
- Store the suggestions so `ListingQualitySuggestionFetcher` implementations can retrieve them

### 4. Verify Decoration

The decorator layer picks up new model versions automatically — no decorator changes needed:

1. `getAllExperiments()` / `assignAndGetAllExperiments()` checks the new setting → includes new model version in `ExperimentationStatus`
2. `HeroImageSuggestion.selectByExperiment()` keeps the suggestion if its model version matches
3. `applySuggestions()` applies the image swap or focus crop

### 5. Deploy Considerations

- Deploy the setting definition and mapping **before** enabling the experiment
- The setting starts with `defaultValue = false` — no retailers are affected until configured
- New enum values must be deployed before they are persisted (backward compatibility)

### Adding an Entirely New Experiment Type

If adding a category beyond the nine maps above:

1. Add a new map in `ListingQualityProductExperimentation.Companion`
2. Add a new field to `ExperimentationStatus`
3. Update `getAllExperiments()` and `assignAndGetAllExperiments()`
4. Update `applySuggestions()` or create a new application method in `ProductExperimentationDecorator`
5. Update each surface's decorator to handle the new experiment type

## Review Rules

When reviewing changes to experiment settings or configuration:

- [ ] New `ExperimentSetting` uses `RetailerTokenInSession` identifier
- [ ] Setting → `ModelVersion` mapping added to the correct map among the nine in `ListingQualityProductExperimentation` (HIS, FOCUS, non-hero FOCUS, description, description replacement, PDP sections, title, image replacement, enriched images)
- [ ] `defaultValue = false` and `defaultTestValue = true` — matching defaults fail settings validation
- [ ] `exposeToPages` includes `PUBLIC` so assign-on-view does not drop the setting
- [ ] Launch PRs ship FSL at `traffic = ZERO_PERCENT` (see [launch-ds.md](launch-ds.md))
- [ ] Image replacement versions have a behaviour line in `ImageReplacementPriority.BEHAVIORS` at the same position as their map line
- [ ] New `ModelVersion` enum deployed before being persisted (backward compatibility)
- [ ] **Treatment and control assignment**: The experiment setting must be evaluated for both treatment and control retailers — skipping evaluation for control users means they are never assigned to the experiment, which corrupts experiment metrics. Verify that assignment is recorded regardless of whether the retailer sees experimental or original content.
- [ ] **Assignment impact**: Changes to `ListingQualityProductExperimentation` — its maps or method logic — affect experiment assignment and decoration across multiple surfaces. Do not rely on a per-surface list of which maps reach which path; read the actual call site:
  - `getCurrentExperiments(modelVersions, suggestionTypes)` — pure map lookup with no setting evaluation or assignment. It returns the settings for whatever model versions are present in `modelVersions`, which callers build from the suggestion objects they fetched (usually via `modelVersionsForAssignment`). Assign-on-view producers (tiles, PDP, previously ordered) use it and the frontend assigns on view.
  - Which versions are present depends on the fetch's `ContentSuggestionType` set and on Dynamo merging. `DynamoDbListingQualitySuggestionFetcher.mergeSuggestions` copies every non-null Dynamo field (title, markdown description, PDP sections, crops, replacements) onto the suggestion, so fields can appear outside the requested types (for example title on an `ImageOnly` fetch). PIE settings are only returned when `ContentSuggestionType.EnrichedImages` is passed.
  - Non-hero FOCUS versions depend on the shown-image inputs to `modelVersionsForAssignment`. Crops are kept only if applicable to `shownImagesByProductToken` / `shownOptionImagesByProductToken`, which default to just the current image; a product missing from `currentImagesByProductToken` keeps all of its non-hero FOCUS versions.
  - `SettingsToAssignOnProductViewProducer` (tiles) explicitly clears non-hero FOCUS, description, markdown description (description replacement), and PDP sections versions before calling `getCurrentExperiments`.
  - `getAllExperiments()` — read-only. Evaluates every map except non-hero FOCUS (`enabledNonHeroFocusModelVersions` stays empty) and records no assignment.
  - `assignAndGetAllExperiments(modelVersions, suggestionTypes)` — records assignment only for HIS, hero FOCUS, non-hero FOCUS, and image replacement versions present in `modelVersions`, plus PIE when `ContentSuggestionType.EnrichedImages` is passed. Title, description, description replacement, and PDP sections are hard-coded to empty lists, so editing those maps never changes this method's assignment or output.

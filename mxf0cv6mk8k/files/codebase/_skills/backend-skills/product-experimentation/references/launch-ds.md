# Launch (DS)

Write the launch for a new PLQ model version. The launch has two halves:

- **Backend PR**: the setting, its FSL at 0% traffic, the experiment map line, a proto enum value when the version is new, and, for image replacement, a behaviour line.
- **Datascience PR**: the version's line in the field registry, with its writer DAG id.

Traffic, treatment ratio, and ramp stay on the setting's normal FSL later. Do not add an Admin2 Experiments page. Hand ramps and conclusions to [rollout-analysis.md](../../faire-settings-backend/references/rollout-analysis.md), and cleanup to [faire-settings-backend](../../faire-settings-backend/SKILL.md) (and `faire-settings` for cross-client cleanup).

## Ask first

Collect all five before writing files. Use `AskUserQuestion` when any is missing:

- **Field** — title, description replacement, FOCUS, non-hero FOCUS, HIS, image replacement, PIE / enriched images, or PDP sections
- **Model version** — the enum name to map to, or that it needs a new proto value
- **Owner** — who owns the launch PR
- **Writer DAG** — the id of the datascience DAG that writes this version
- **Audience** — who should be in the FSL audience, or "copy today's FSL for this field"

Name the setting `ENABLE_<NAME>_RETAILER_EXPERIENCE_<YYMMDD>` with today's date suffix. Put the owner on the PR.

## Setting

File: `core/core-product-listing-quality/core-product-listing-quality-settings/src/main/kotlin/com/faire/settings/CoreProductListingQualitySettings.kt`

Copy the live title V4 setting (`ENABLE_TITLE_V4_RETAILER_EXPERIENCE_260928`). `defaultTestValue` must differ from `defaultValue` or `maybeCheckDefaultValueAndTestValue` rejects the setting. `exposeToPages` must include `PUBLIC` or `AssignOnViewSettingValidator` drops it from assign-on-view (the assignment API 404s for non-public settings).

```kotlin
val ENABLE_<NAME>_RETAILER_EXPERIENCE_<YYMMDD>: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
    identifierType = RetailerTokenInSession,
    docs = "<what treatment shows>. Maps to <ModelVersion enum>.<VERSION>.",
    defaultValue = false,
    defaultTestValue = true,
    exposeToPages = exposeToPages(PUBLIC, LOGGED_IN_RETAILER_WEB),
    notifyAfter = "<about 6 months out>",
    productArea = ProductArea.PRODUCT_LISTING_QUALITY,
    recordAccessInActionMetadata = true,
)
```

PIE / image enrichment also exposes native retailer pages, matching `ENABLE_PIE_ENRICHED_IMAGES_V2_261020`:

```kotlin
exposeToPages = exposeToPages(PUBLIC, RETAILER_WEB, RETAILER_IOS, RETAILER_ANDROID),
```

`notifyAfter` is a `"YYYY-MM-DD"` string about six months out.

## FSL at 0%

File: `core/core-product-listing-quality/core-product-listing-quality-settings/src/settingsValues/kotlin/com/faire/product_listing_quality/CoreProductListingQualitySettingsConfigurationModule.kt`

Ship `traffic = ZERO_PERCENT` in production. Staging can turn the setting on for a testing segment. Copy audience `criteria` from the notes below (or from the field's latest live FSL) unless the user gave a different audience.

```kotlin
setting(ENABLE_<NAME>_RETAILER_EXPERIENCE_<YYMMDD>) {
    staging {
        segments {
            testSegment("testing") { directValue { true } }
            default { directValue = false }
        }
    }
    production {
        segments {
            testSegment("testing") { directValue { true } }
            audience(name = "<audience name>") {
                criteria {
                    userType = AudienceCriteria.UserType.RETAILER
                }
                abTest(controlValue = false, treatmentValue = true) {
                    traffic = ZERO_PERCENT
                    treatmentRatio = FIFTY_PERCENT
                }
            }
            default { directValue = false }
        }
    }
}
```

Do not set `traffic` above 0% in the launch PR. Do not set `ending`.

## Audience notes (from today's FSL)

Copy these criteria unless the user overrode audience:

| Field                      | Production audience to copy                                                                                                                                                                                                                                                     |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Title                      | English retailers (`userType = RETAILER`, `language = Language.ENG`). Live reference: `ENABLE_TITLE_V4_RETAILER_EXPERIENCE_260928`.                                                                                                                                             |
| Description replacement V2 | English retailers on web (`RETAILER`, `Language.ENG`, `webClient {}`). Live reference: `ENABLE_DESCRIPTION_FORMATTING_V2_260911` / `_V2_1_261022`.                                                                                                                              |
| FOCUS v3.1                 | Logged-in retailers on web and iOS (`RETAILER`, `webClient {}`, `iOSClient { app = ClientVersion.App.RETAILER }`). Live reference: `ENABLE_FOCUS_V3_1_APPAREL_RETAILER_EXPERIENCE_261015`.                                                                                      |
| Non-hero FOCUS             | Web only (`RETAILER`, `webClient {}`). Live reference: `ENABLE_FOCUS_NON_HERO_RETAILER_EXPERIENCE_261001`.                                                                                                                                                                      |
| PDP sections               | English retailers, same as title, but do not raise production traffic above 0% until `iosClient` and `androidClient` minimum versions exist for the first native builds that render the new PDP section types. Live reference: `ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016`. |
| PIE / enriched images      | Use PIE `exposeToPages` (`PUBLIC`, `RETAILER_WEB`, `RETAILER_IOS`, `RETAILER_ANDROID`). Copy FSL audience from the latest PIE experiment, or `RETAILER` if that block has no audience yet.                                                                                      |
| HIS, image replacement     | Copy the latest FSL audience for that field (usually `userType = RETAILER`).                                                                                                                                                                                                    |

## Map line

File: `core/core-product-listing-quality/core-product-listing-quality-settings/src/main/kotlin/com/faire/product_listing_quality/ListingQualityProductExperimentation.kt`

Add one entry on the field's map in the companion object. Check that file for the current keys rather than copying an old list.

```kotlin
ENABLE_<NAME>_RETAILER_EXPERIENCE_<YYMMDD> to <Recommendation>.ModelVersion.<VERSION>,
```

| Field                   | Map                                                | Enum                                              |
| ----------------------- | -------------------------------------------------- | ------------------------------------------------- |
| HIS                     | `HIS_XP_MODEL_VERSION_MAP`                         | `HeroImageRecommendation.ModelVersion`            |
| FOCUS (hero)            | `FOCUS_XP_MODEL_VERSION_MAP`                       | `HeroImageRecommendation.ModelVersion`            |
| Non-hero FOCUS          | `NON_HERO_FOCUS_XP_MODEL_VERSION_MAP`              | `HeroImageRecommendation.ModelVersion`            |
| Description             | `DESCRIPTION_XP_MODEL_VERSION_MAP` (empty on main) | `DescriptionRecommendation.ModelVersion`          |
| Description replacement | `DESCRIPTION_REPLACEMENT_XP_MODEL_VERSION_MAP`     | `MarkdownDescriptionRecommendation.ModelVersion`  |
| PDP sections            | `PDP_SECTIONS_XP_MODEL_VERSION_MAP`                | `PdpSectionsRecommendation.ModelVersion`          |
| Title                   | `TITLE_XP_MODEL_VERSION_MAP`                       | `TitleRecommendation.ModelVersion`                |
| Image replacement       | `IMAGE_REPLACEMENT_XP_MODEL_VERSION_MAP`           | `HigherResReplacementRecommendation.ModelVersion` |
| Enriched images (PIE)   | `ENRICHED_IMAGES_XP_MODEL_VERSION_MAP`             | `EnrichedImagesRecommendation.ModelVersion`       |

## Proto enum (only if the version is new)

File: `protos/src/main/proto/faire/listing_quality/product_listing_quality_recommendation.proto`

Add the next unused number on that message's `ModelVersion` enum. Existing fields on main keep their numbers; do not reuse a number. Deploy the enum in this launch PR so it lands before anything persists it.

Dynamo and the suggestion cache key versions by string, but the experiment maps still type them as enums, so the enum value is still required.

## Behaviour line (image replacement only)

File: `core/core-product-listing-quality/core-product-listing-quality-api/src/main/kotlin/com/faire/product_listing_quality/suggestion/ImageReplacementPriority.kt`

Every image replacement version needs a line in `ImageReplacementPriority.BEHAVIORS` that picks an existing behaviour. Without it the backend never applies the version.

```kotlin
ModelVersion.<VERSION> to ImageReplacementBehavior.<PINCER, COLOR_LIGHTING or UPSCALE>,
```

- `PINCER`: a new image that replaces the hero, with FOCUS looked up on the replacement image. Only the hero and Cloudinary crop tags carry over.
- `COLOR_LIGHTING`: the original image with its pixels edited, so it keeps every crop tag and FOCUS is looked up on the original image.
- `UPSCALE`: a larger copy of the original with the same framing. Only the hero and Cloudinary crop tags carry over, since pixel crops don't line up at the new size, and FOCUS is looked up on the original image because its crops are percentages.

Order is apply priority, and the first enabled version that applies wins. Put the line at the same position as the setting's line in `IMAGE_REPLACEMENT_XP_MODEL_VERSION_MAP`. Add both last unless the owner asks for a different priority. `ImageReplacementPriorityTest` fails when the two orders disagree.

If no existing behaviour fits (for example a square-only replacement that cannot show on a 3x4 surface), stop. A new behaviour is backend work, so ask for a Listing Quality backend engineer.

Only image replacement has a behaviour line. Every other field skips this step but still needs its field registry line below.

## Field registry (datascience PR)

File: `airflow/dags/brand_ds/listing_quality/content_suggestions/field_registry.py` in [Faire/datascience](https://github.com/Faire/datascience/tree/master/airflow/dags/brand_ds/listing_quality/content_suggestions)

Add the version to the field's `versions` in `FIELDS`, mapped to the id of the only DAG allowed to write it:

```python
"<VERSION>": "<writer_dag_id>",
```

The task group refuses an unlisted version when the writer DAG parses, so CI's DAG integrity test catches a missing line. See `content_suggestions/README.md` in the same folder for how the writer and registry fit together.

## Review the draft

The backend launch PR should contain all of:

- `defaultTestValue = true` (with `defaultValue = false`)
- `exposeToPages` including `PUBLIC`
- `recordAccessInActionMetadata = true`
- FSL `abTest` with `traffic = ZERO_PERCENT`
- For image replacement, a behaviour line at the same position as the map line

The datascience PR should list the version and its writer DAG id in `field_registry.py`.

Then stop. Ramps, conclusions, and cleanup are other skills.

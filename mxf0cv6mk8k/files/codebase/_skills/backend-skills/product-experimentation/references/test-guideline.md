# Writing Product Experimentation Integration Tests for a Surface

A "surface" is any API endpoint that returns product content to retailers.

## Table of Contents

1. [Test Scenarios](#test-scenarios)
   - [ImageExperimentationTest](#imageexperimentationtest) — Scenarios 1-4
   - [TitleExperimentationTest](#titleexperimentationtest-scenarios) — Optional title replacement scenario
   - [Assignment Recording](#assignment-recording) — Client-side vs server-side
   - [AssignmentTest — Client-Side](#assignmenttest--client-side-settingstoassignonview) — Scenarios 5-7
   - [AssignmentTest — Server-Side](#assignmenttest--server-side-fakesettingassignmentrecorder) — Scenarios 5s-7s
2. [Test Structure Template](#test-structure-template)
   - [JUnit 5 / Misk](#junit-5--misk-search-layout-misk-based-surfaces) — flat test classes (no nested/inner classes)
   - [JUnit 4 / Monolith](#junit-4-monolith-surfaces) — flat test classes (no `@RunWith(Enclosed::class)`)
3. [Key Classes](#key-classes)
   - [TestProductExperimentation](#testproductexperimentation) — Experiment setup
   - [Suggestion Creation](#suggestion-creation) — `TestSetupHelper` (Misk) / `TestHeroImageSuggestionHelper` (monolith)
   - [FakeSettingAssignmentRecorder](#fakesettingassignmentrecorder) — Server-side assignment verification
4. [Reference Implementations](#reference-implementations)
5. [Important Notes](#important-notes)
6. [Review Rules](#review-rules)

## Test Scenarios

Every `{Surface}ProductExperimentationTest` should cover the `ImageExperimentationTest` scenario set (Scenarios 1-4). Add `AssignmentTest` scenarios when the surface records experiment assignment, based on the mechanism described in [Assignment Recording](#assignment-recording) below.

**Additional surface-specific tests:** The scenarios below cover the standard image (HIS/FOCUS) and assignment tests. Surfaces that run title replacement experiments add a separate [`TitleExperimentationTest`](#titleexperimentationtest-scenarios) section. Keep each experiment type in its own commented section — do not mix different experiment types in one section.

### ImageExperimentationTest

#### Scenario 1: `image does not change when experimentation is not enabled`

```text
Arrange:
  - productExperimentation.setupExperimentation(controlHisModelVersions = listOf(hisModelVersion))
  - Create a product with 2 images: one HERO, one PRODUCT
  - Create a SWAP suggestion for the product
Act:
  - Call the surface API as a retailer
Assert:
  - Returned image token equals the ORIGINAL hero image token
```

#### Scenario 2: `image is swapped when HIS experiment is enabled`

```text
Arrange:
  - productExperimentation.setupExperimentation(enableHisModelVersions = listOf(hisModelVersion))
  - Create a product with 2 images: one HERO, one PRODUCT
  - Create a SWAP suggestion with the same HIS model version
Act:
  - Call the surface API as a retailer
Assert:
  - Returned image token equals the SUGGESTED image token
```

#### Scenario 3: `image has fastly crop applied when Focus experiment is enabled`

```text
Arrange:
  - productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(focusModelVersion))
  - Create a HERO image (via testSetupHelper.createImage or equivalent)
  - Create a product with that HERO image
  - Create a CROP suggestion with the same Focus model version
    CRITICAL: The suggested image's URL MUST be identical to the hero image's URL.
    Use `url = heroImage.url!!` — do NOT use a separate randomImageUrl().
    applySuggestions() compares URLs to verify the crop applies to the correct image;
    a mismatch causes the crop to be silently skipped.
  - The suggested image should carry the Fastly tag (built from FastlyImageParams)
Act:
  - Call the surface API as a retailer
Assert:
  - Returned image's optimizedUrl contains "bg-color={bgColor}"
  - Returned image's optimizedUrl contains "precrop={preCrop}"
  - Returned image's optimizedUrl contains "canvas={canvas}"
```

**Correct pattern for CROP suggestion:**

```kotlin
val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
val suggestedImage = Image(
    token = testSetupHelper.createImage().token,
    url = heroImage.url!!,  // MUST match hero image URL
    tags = listOf(fastlyTag),
)
```

#### Scenario 4: `images are correctly swapped and cropped with multiple experiments`

```text
Arrange:
  - productExperimentation.setupExperimentation(
        enableHisModelVersions = listOf(hisModelVersion1, hisModelVersion2),
        enableFocusModelVersions = listOf(focusModelVersion1, focusModelVersion2),
    )
  - Create 2 products with both SWAP and CROP suggestions
    NOTE: The HIS-swapped image should carry the Fastly tag so applyFocus() can build the optimizedUrl
Act:
  - Call the surface API as a retailer to get both products
Assert for each product:
  - Image token equals the SUGGESTED image token (swap applied)
  - Image optimizedUrl contains the expected Fastly params (crop applied on top of swap)
```

**Recommended helper pattern:**

```kotlin
private data class ProductWithSuggestion(
    val token: Token<PRODUCT>,
    val suggestedImageToken: String,
)

private fun createProductWithSwapAndFastlySuggestions(
    hisModelVersion: ModelVersion,
    focusModelVersion: ModelVersion,
    preCrop: String,
    bgColor: String,
): ProductWithSuggestion {
    val heroImage = /* create HERO image */
    val fastlyTag = FastlyImageParams(
        preCrop = preCrop,
        canvas = "1:1",
        bgColor = bgColor,
    ).withModelVersion(focusModelVersion)
        .toTag(FastlyImageParams.Type.XP_FASTLY_1X1)
    val productImage = /* create PRODUCT image with tags = listOf(fastlyTag) */
    val product = /* create product with heroImage + productImage, bestImage = heroImage */

    /* create SWAP suggestion: suggestedImage = productImage, modelVersion = hisModelVersion */
    /* create CROP suggestion: suggestedImage = productImage, modelVersion = focusModelVersion */

    return ProductWithSuggestion(
        token = product.token,
        suggestedImageToken = productImage.token!!,
    )
}
```

### TitleExperimentationTest Scenarios

Use this pattern for surfaces that support PLQ (Product Listing Quality) title experiments. Title suggestions replace the displayed product name for retailers in the treatment group. `enableTitleModelVersions` and `controlTitleModelVersions` are accepted by the same `setupExperimentation()` method used for HIS/FOCUS, and the suggestion seeding helper (e.g. `seedDynamoTitleSuggestion` on PDP) is surface-specific — check the reference implementation for your surface.

Reference implementation: `PdpProductExperimentationTest` in `backend-product-details-page`.

#### Scenario: `title is replaced only when title experiment is enabled`

A single test covers both control and treatment by calling `setupExperimentation()` twice in sequence — once to place the retailer in control, once to flip them into treatment. Each call is a full overwrite of the previous setting state (not a merge), so the same product, same suggestion, and same model version can be reused across both buckets.

```text
Arrange:
  - Create a product with a known original title (e.g., "Original Name")
  - Seed a title suggestion via the surface-specific helper

Act & Assert (control bucket):
  - Setup experimentation with control title model version (e.g., TitleRecommendation.ModelVersion.V3)
  - Call the surface API as a logged-in retailer
  - Assert the product name is the original name

Act & Assert (treatment bucket):
  - Setup experimentation with treatment title model version (e.g., TitleRecommendation.ModelVersion.V3)
  - Call the surface API as a logged-in retailer
  - Assert the product name is the suggested title
```

### Assignment Recording

There are two mechanisms for recording experiment assignment. The mechanism determines whether you need an `AssignmentTest` class and what to assert on.

| Mechanism                                      | How it works                                                                                                                                                                                                   | Surfaces                                                                                          | AssignmentTest?                                          |
| ---------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------- | -------------------------------------------------------- |
| **Client-side** (`settingsToAssignOnView`)     | A producer (e.g., `SettingsToAssignOnProductViewProducer`) populates `settingsToAssignOnView` on each product tile. The frontend reads these settings and records assignment when the product comes into view. | Brand page, Search, Category navigation, PDP, Carts, Layout enrichment, Product-based collections | Yes — assert on `settingsToAssignOnView` in the response |
| **Server-side** (`assignAndGetAllExperiments`) | The decorator calls `decorateAndAssignExperiments()`, which internally calls `assignAndGetAllExperiments()` to record assignment as a side effect via `SettingAssignmentRecorder`.                             | Orders, Help center, Retailer insights                                                            | Yes — assert via `FakeSettingAssignmentRecorder`         |

If a surface does **not** record assignment through either mechanism, skip `AssignmentTest` entirely — only `ImageExperimentationTest` is needed.

### AssignmentTest — Client-Side (`settingsToAssignOnView`)

Use this pattern for surfaces where assignment is recorded client-side via `settingsToAssignOnView` on product tiles. Check the reference table's "Assignment type" column to confirm.

#### Scenario 5: `settings to assigns is correctly created for product`

```text
Arrange:
  - Enable HIS + Focus experiments
  - Create a product WITH suggestions matching the enabled experiments
  - Create a product WITHOUT suggestions
Act:
  - Call the surface API as a logged-in retailer
Assert:
  - Product WITH suggestions has settingsToAssign containing HIS and Focus setting names
  - Product WITHOUT suggestions does NOT have those settings
```

#### Scenario 6: `settings to assigns is still created for product when retailer is in control group`

```text
Arrange:
  - productExperimentation.setupExperimentation(
        controlHisModelVersions = listOf(hisModelVersion),
        controlFocusModelVersions = listOf(focusModelVersion),
    )
  - Create a product with suggestions matching these model versions
Act:
  - Call the surface API as a logged-in retailer
Assert:
  - Image is NOT swapped (original hero image is returned — retailer is in control)
  - settingsToAssign contains 2 PLQ settings (1 HIS + 1 FOCUS)
    NOTE: Filter to only PLQ settings before asserting:
    val plqSettings = tile.settingsToAssignOnView.filter { settingName ->
        TestProductExperimentation.TEST_HIS_XPS.any { it.name == settingName } ||
            TestProductExperimentation.TEST_FOCUS_XPS.any { it.name == settingName }
    }
    assertThat(plqSettings).hasSize(2)
```

#### Scenario 7: `settings to assigns is empty for logged-out retailer`

**Surface compatibility:** Not all surfaces support this scenario. Some endpoints
(e.g., Search and Category Navigation in `layout`) early-return an empty response
when `retailerToken` is null, so no product tiles are returned for anonymous users.
Only include this test for surfaces whose endpoint returns product data without a
retailer token (e.g., Brand page in `search`). Skip this scenario for surfaces
where the endpoint requires a logged-in retailer to return products.

```text
Arrange:
  - Enable HIS experiment
  - Create a product with suggestions
Act:
  - Call the surface API as a LOGGED-OUT (anonymous) retailer
    (Surface-specific — for Brand page/search, use AnonymousUserTester.Factory)
Assert:
  - settingsToAssign does not contain any PLQ experiment settings
```

### AssignmentTest — Server-Side (`FakeSettingAssignmentRecorder`)

Use this pattern for surfaces where the decorator calls `decorateAndAssignExperiments()`, recording assignment server-side. There is no `settingsToAssignOnView` field in the response — instead, inject `FakeSettingAssignmentRecorder` and assert that assignments were recorded.

#### Scenario 5s: `experiment assignment is recorded when experiments are enabled`

**IMPORTANT:** Use `setupExperimentationWithAssignment()` (not `setupExperimentation()`) so that `FakeSettingAssignmentRecorder` captures assignments.

```text
Arrange:
  - productExperimentation.setupExperimentationWithAssignment(
        enableHisModelVersions = listOf(hisModelVersion),
        enableFocusModelVersions = listOf(focusModelVersion),
    )
  - Create a product WITH suggestions matching the enabled experiments
Act:
  - Call the surface API as a logged-in retailer
Assert:
  - val plqAssignmentCount = (TestProductExperimentation.TEST_HIS_XPS + TestProductExperimentation.TEST_FOCUS_XPS)
        .sumOf { settingAssignmentRecorder.countAssignments(it) }
    assertThat(plqAssignmentCount).isGreaterThan(0)
```

#### Scenario 6s: `experiment assignment is recorded in control group but images are not changed`

```text
Arrange:
  - productExperimentation.setupExperimentationWithAssignment(
        controlHisModelVersions = listOf(hisModelVersion),
        controlFocusModelVersions = listOf(focusModelVersion),
    )
  - Create a product with suggestions matching these model versions
Act:
  - Call the surface API as a logged-in retailer
Assert:
  - Image is NOT swapped (original hero image is returned — retailer is in control)
  - Assignment IS recorded for PLQ settings:
    val plqAssignmentCount = (TestProductExperimentation.TEST_HIS_XPS + TestProductExperimentation.TEST_FOCUS_XPS)
        .sumOf { settingAssignmentRecorder.countAssignments(it) }
    assertThat(plqAssignmentCount).isGreaterThan(0)
```

#### Scenario 7s: `no experiment assignment is recorded for logged-out retailer`

**Surface compatibility:** Same rules as Scenario 7 — only include if the surface
endpoint returns product data for anonymous users. Skip for surfaces that require
a logged-in retailer.

```text
Arrange:
  - productExperimentation.setupExperimentationWithAssignment(
        enableHisModelVersions = listOf(hisModelVersion),
    )
  - Create a product with suggestions
Act:
  - Call the surface API as a LOGGED-OUT (anonymous) retailer
Assert:
  - For each PLQ setting in TestProductExperimentation.TEST_HIS_XPS:
    settingAssignmentRecorder.countAssignments(setting) == 0
```

## Test Structure Template

### JUnit 5 / Misk (search, layout, Misk-based surfaces)

Use a single flat test class. Do **not** use `@Nested` or `inner class` in tests.

**Client-side assignment surfaces:**

```kotlin
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class {Surface}ProductExperimentationTest {
    @MiskTestModule
    val module = /* surface-specific test module */

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation
    // Suggestion creation helper (TestSetupHelper or TestHeroImageSuggestionHelper)
    // Anonymous user tester factory (only if Scenario 7 is applicable — see reference table)

    @BeforeEach
    fun setUp() {
        // Create brand, retailer user, etc.
    }

    // ImageExperimentationTest scenarios
    @Test @RunJobs
    fun `image does not change when experimentation is not enabled`() { ... }

    @Test @RunJobs
    fun `image is swapped when HIS experiment is enabled`() { ... }

    @Test @RunJobs
    fun `image has fastly crop applied when Focus experiment is enabled`() { ... }

    @Test @RunJobs
    fun `images are correctly swapped and cropped with multiple experiments`() { ... }
    // AssignmentTest scenarios
    @Test @RunJobs
    fun `settings to assigns is correctly created for product`() { ... }

    @Test @RunJobs
    fun `settings to assigns is still created when retailer is in control group`() { ... }

    // Include only if the surface endpoint returns product data for anonymous users.
    // Check the "Scenario 7 (logged-out)" column in the reference table.
    @Test @RunJobs
    fun `settings to assigns is empty for logged-out retailer`() { ... }
}
```

### JUnit 4 (monolith surfaces)

Use a single flat test class. Do **not** use `@RunWith(Enclosed::class)` or nested class hierarchies.

**Server-side assignment surfaces:**

```kotlin
internal class {Surface}ProductExperimentationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(ProductListingQualityModule)
        .build()

    @Inject
    lateinit var productExperimentation: TestProductExperimentation

    @Inject
    lateinit var heroImageSuggestionHelper: TestHeroImageSuggestionHelper

    // shared fields: retailerUser, brand, brandUser, etc.

    @Before
    fun setUp() {
        // Create brand, retailer user, etc.
    }

    // ImageExperimentationTest scenarios
    @Test // Add @RunJobs if the surface's flow requires async job execution
    fun `image does not change when experimentation is not enabled`() { ... }

    @Test
    fun `image is swapped when HIS experiment is enabled`() { ... }

    @Test
    fun `image has fastly crop applied when Focus experiment is enabled`() { ... }

    @Test
    fun `images are correctly swapped and cropped with multiple experiments`() { ... }
    // AssignmentTest scenarios
    @Test
    fun `experiment assignment is recorded when experiments are enabled`() { ... }

    @Test
    fun `experiment assignment is recorded in control group but images are not changed`() { ... }

    // Include only if the surface supports anonymous access.
    @Test
    fun `no experiment assignment is recorded for logged-out retailer`() { ... }
}
```

**Client-side assignment surfaces (JUnit 4):** Same single-class structure, but assignment scenarios assert on `settingsToAssignOnView` instead of `FakeSettingAssignmentRecorder`.

## Key Classes

### `TestProductExperimentation`

**Location:** `core/core-product-listing-quality/core-product-listing-quality-settings/core-product-listing-quality-settings-test/src/main/kotlin/com/faire/product_listing_quality/TestProductExperimentation.kt`

**Dependency:**

```kotlin
integrationTestImplementation(project(":core:core-product-listing-quality:core-product-listing-quality-settings:core-product-listing-quality-settings-test"))
```

**Two setup methods:**

| Method                                 | How it writes settings                                                                  | Use for                                                                                        |
| -------------------------------------- | --------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| `setupExperimentation()`               | `writeSingleValue()` — direct value override                                            | Image tests (Scenarios 1-4) and client-side assignment tests (Scenarios 5-7)                   |
| `setupExperimentationWithAssignment()` | `writeConfiguration()` with `abTest()` — proper A/B test with treatment/control buckets | Server-side assignment tests (Scenarios 5s-7s) that assert via `FakeSettingAssignmentRecorder` |

`setupExperimentation()` bypasses the assignment recording framework because `writeSingleValue()` sets a flat value without experiment buckets. `setupExperimentationWithAssignment()` configures a real A/B test so `FakeSettingAssignmentRecorder` captures the assignment when the setting is evaluated.

Both methods accept the same parameters: `enableHisModelVersions`, `enableFocusModelVersions`, `controlHisModelVersions`, `controlFocusModelVersions`, `enableTitleModelVersions`, `controlTitleModelVersions`.

**Usage — `setupExperimentation()` (image tests + client-side assignment):**

```kotlin
@Inject
private lateinit var productExperimentation: TestProductExperimentation

// Enable specific experiments (retailer in treatment group):
productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.HIS_V5_FINE))
productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(ModelVersion.FOCUS_V2))
productExperimentation.setupExperimentation(
    enableHisModelVersions = listOf(ModelVersion.HIS_V5_FINE, ModelVersion.HIS_V5_BAD),
    enableFocusModelVersions = listOf(ModelVersion.FOCUS_V2, ModelVersion.FOCUS_V2_ZOOM_OUT),
)

// Place retailer in the control group:
productExperimentation.setupExperimentation(
    controlHisModelVersions = listOf(ModelVersion.HIS_V5_FINE),
    controlFocusModelVersions = listOf(ModelVersion.FOCUS_V2),
)
```

**Usage — `setupExperimentationWithAssignment()` (server-side assignment tests):**

```kotlin
// Enable experiments with assignment recording:
productExperimentation.setupExperimentationWithAssignment(
    enableHisModelVersions = listOf(ModelVersion.HIS_V5_FINE),
    enableFocusModelVersions = listOf(ModelVersion.FOCUS_V2),
)

// Control group with assignment recording:
productExperimentation.setupExperimentationWithAssignment(
    controlHisModelVersions = listOf(ModelVersion.HIS_V5_FINE),
    controlFocusModelVersions = listOf(ModelVersion.FOCUS_V2),
)
```

**Parameters (same for both methods):**

| Parameter                   | Effect                                                                                                    |
| --------------------------- | --------------------------------------------------------------------------------------------------------- |
| `enableHisModelVersions`    | Maps settings to these HIS model versions with value `true` (treatment group — images will be swapped)    |
| `enableFocusModelVersions`  | Maps settings to these Focus model versions with value `true` (treatment group — crops will be applied)   |
| `controlHisModelVersions`   | Maps settings to these HIS model versions with value `false` (control group — original images shown)      |
| `controlFocusModelVersions` | Maps settings to these Focus model versions with value `false` (control group — original images shown)    |
| `enableTitleModelVersions`  | Maps settings to these Title model versions with value `true` (treatment group — titles will be replaced) |
| `controlTitleModelVersions` | Maps settings to these Title model versions with value `false` (control group — original titles shown)    |

A model version cannot appear in both the enable and control lists. The total of enable + control for each type (HIS, Focus, or Title) must be at most 2.

### Suggestion Creation

Different surfaces use different helpers. Check the reference implementation for your surface.

#### Option A: `TestSetupHelper` (search surfaces)

```kotlin
@Inject
private lateinit var testSetupHelper: TestSetupHelper

val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
val productImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)

val product = testSetupHelper.createProductForBrand(
    brandToken = brand.token,
    images = listOf(heroImage, productImage),
    bestImage = heroImage,
)

// SWAP suggestion (HIS):
testSetupHelper.createHeroImageSuggestions(
    productToken = product.token,
    brandToken = brand.token,
    suggestedImage = productImage,
    modelVersion = ModelVersion.HIS_V5_FINE,
    type = ListingQualityHeroImageSuggestionType.SWAP,
)

// CROP suggestion (Focus):
testSetupHelper.createHeroImageSuggestions(
    productToken = product.token,
    brandToken = brand.token,
    suggestedImage = heroImage,
    modelVersion = ModelVersion.FOCUS_V2,
    type = ListingQualityHeroImageSuggestionType.CROP,
)
```

#### Option B: `TestHeroImageSuggestionHelper` (monolith surfaces)

**Location:** `backend/backend-product-listing-quality/src/testFixtures/kotlin/com/faire/product_listing_quality/hero_image/suggestions/TestHeroImageSuggestionHelper.kt`

**Dependency:**

```kotlin
integrationTestImplementation(testFixtures(project(":backend:backend-product-listing-quality")))
```

**Usage:**

```kotlin
@Inject
private lateinit var heroImageSuggestionHelper: TestHeroImageSuggestionHelper

// SWAP suggestion (HIS):
heroImageSuggestionHelper.createSwapSuggestion(
    productToken = product.token!!.toToken(),
    currentHeroImageToken = originalHeroImage.token!!.toToken(),
    suggestedImageToken = suggestedImage.token!!.toToken(),
    modelVersion = ModelVersion.HIS_V5_FINE,
    brandToken = brand.token!!.toToken(),
)

// Fastly CROP suggestion (Focus):
heroImageSuggestionHelper.createFastlySuggestion(
    productToken = product.token!!.toToken(),
    heroImageToken = heroImage.token!!.toToken(),
    modelVersion = ModelVersion.FOCUS_V2,
    params = mapOf(
        FastlyImageParams.Type.XP_FASTLY_1X1 to FastlyImageParams(
            preCrop = "776,776,x0,y0,safe",
            canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
            bgColor = "FFFFFF",
        ).withModelVersion(ModelVersion.FOCUS_V2),
    ),
    brandToken = brand.token!!.toToken(),
)
```

### `FakeSettingAssignmentRecorder`

Used to verify server-side experiment assignment in integration tests. When `assignAndGetAllExperiments()` records an assignment, it goes through `SettingAssignmentRecorder`, which is bound to `FakeSettingAssignmentRecorder` in tests via `TestSettingAssignmentModule`.

**Location:** `core/core-settings/src/testFixtures/kotlin/com/faire/settings/FakeSettingAssignmentRecorder.kt`

**Dependency:** Already available via `core-settings` test fixtures (included transitively by most test modules).

**Usage:**

```kotlin
@Inject
private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

// Assert that assignment was recorded for a specific setting:
settingAssignmentRecorder.assertAssignments(CoreProductListingQualitySettings.MY_EXPERIMENT_SETTING)

// Assert no assignment was recorded:
settingAssignmentRecorder.assertNoAssignments(CoreProductListingQualitySettings.MY_EXPERIMENT_SETTING)

// Assert retailer was bucketed into a specific group (treatment or control):
settingAssignmentRecorder.assertBucketed(setting, retailerIdentifier, settingValue = true)   // treatment
settingAssignmentRecorder.assertBucketed(setting, retailerIdentifier, settingValue = false)  // control

// Count assignments (useful when asserting across multiple PLQ settings):
val plqAssignmentCount = (TestProductExperimentation.TEST_HIS_XPS + TestProductExperimentation.TEST_FOCUS_XPS)
    .sumOf { settingAssignmentRecorder.countAssignments(it) }
assertThat(plqAssignmentCount).isGreaterThan(0)

// Get raw assignment records for detailed inspection:
val assignments = settingAssignmentRecorder.getAssignments(setting)
```

### `ProductListingQualityModule`

Most surfaces need this module registered in their test rule/module. Add it to `addOverrideModules(...)`.

**Location:** `backend/backend-product-listing-quality/src/main/kotlin/com/faire/product_listing_quality/ProductListingQualityModule.kt`

## Reference Implementations

### Primary references (standardized)

| Surface             | Test file                                        | Project          | Image extraction                                     | Assignment type | Assignment assertion            | Scenario 7 (logged-out) |
| ------------------- | ------------------------------------------------ | ---------------- | ---------------------------------------------------- | --------------- | ------------------------------- | ----------------------- |
| Brand page          | `BrandPageProductExperimentationTest`            | `search`         | `tile.bestImage`                                     | Client-side     | `tile.settingsToAssignOnView`   | Yes                     |
| Search              | `SearchProductExperimentationTest`               | `layout`         | `LeanProductTile` from `layoutComponents.components` | Client-side     | `tile.settingsToAssignOnView`   | No (empty response)     |
| Category navigation | `CategoryNavigationProductExperimentationTest`   | `layout`         | `LeanProductTile` from `layoutComponents.components` | Client-side     | `tile.settingsToAssignOnView`   | No (empty response)     |
| Orders (list)       | `ListBrandOrderGroupsProductExperimentationTest` | `backend-orders` | `brandOrders.single().items.map { it.image }`        | Server-side     | `FakeSettingAssignmentRecorder` | No                      |

### Secondary references (older)

| Surface             | Test file                                        | Project                        | Image extraction                                      | Assignment type |
| ------------------- | ------------------------------------------------ | ------------------------------ | ----------------------------------------------------- | --------------- |
| PDP                 | `PdpProductExperimentationDecorationTest`        | `backend-product-details-page` | `response.product!!.visuals!!.images`                 | Client-side     |
| Orders (details)    | `OrderDetailsV2ListingQualityTest`               | `backend-orders`               | `details.brandOrders.single().items.single().image`   | Server-side     |
| Carts               | `GetCartV2ActionHeroImageExperimentTest`         | `carts`                        | `brandCarts.single().cartItems.values.single().image` | Client-side     |
| Layout (enrichment) | `RpcEnrichmentProductProducerListingQualityTest` | `layout`                       | `enrichedProduct.bestImage`                           | Client-side     |
| Retailers           | `RetailerInsightListingQualityTest`              | `backend-retailers`            | `insightTiles.single().products.single().image`       | Server-side     |
| Help Center         | `ChatBotApiOrderFetcherTest` (componentTest)     | `backend-help-center`          | `brandOrders.single().items.single().image`           | Server-side     |
| Settings assignment | `SettingsToAssignOnProductViewProducerTest`      | `core-enrichment`              | `producer.produce(...)[productToken]`                 | Client-side     |

## Important Notes

- Retailer must be in a session when the surface API is called
- Suggestion's model version must match an enabled experiment's model version
- For Fastly crop tests, create the Fastly suggestion on the image that will be the hero at display time (if also doing a swap, use the _suggested_ image)
- **FOCUS crop URL pitfall:** When creating a CROP suggestion, the suggested image's `url` must exactly match the hero image's `url`. `applySuggestions()` compares URLs to verify the crop target; a mismatch silently skips the crop. If the hero image was created via `testSetupHelper.createImage()`, use `url = heroImage.url!!` on the suggested image — do **not** use a separate `randomImageUrl()`.
- **`@RunJobs`:** Add this annotation when the test setup or API call enqueues async jobs (via `JobPublisher`) that must complete for the test to work. This is surface-specific:
  - **Search/layout surfaces** (using `TestSetupHelper`): Needed — product creation triggers indexing jobs
  - **Monolith surfaces** (using `ProductBuilder`): Usually not needed — product creation and API calls work directly with the database. Exception: surfaces whose flow involves async job processing (e.g., retailer insights)
  - When in doubt, check existing tests for the surface
- Use `// Arrange`, `// Act`, `// Assert` comments in each test method to clearly separate setup, execution, and verification
- **Client-side assignment:** `settingsToAssignOnView` can contain non-PLQ settings — always filter to PLQ settings before asserting counts
- **Server-side assignment:** Inject `FakeSettingAssignmentRecorder` and use `assertAssignments()` / `countAssignments()` / `assertBucketed()` — do not look for `settingsToAssignOnView` in the response (it won't be there)
- **Control group testing:** Use `controlHisModelVersions` / `controlFocusModelVersions` to place a retailer in the control group. The experiment setting is mapped to the model version but set to `false`. This is preferred over calling `setupExperimentation()` with no args, which relies on default padding model versions that may not match your suggestion model versions.
- **Setup method choice:** Use `setupExperimentation()` for image tests and client-side assignment tests. Use `setupExperimentationWithAssignment()` for server-side assignment tests — it configures a proper A/B test so `FakeSettingAssignmentRecorder` captures the assignment. Using `setupExperimentation()` with `FakeSettingAssignmentRecorder` assertions will silently pass with zero assignments.
- **Test class naming:** Detekt requires test class names to end with `Test`. Use `{Surface}ProductExperimentationTest`, not `*TestScenario`.
- **No nested/inner test classes:** Do not use `@Nested`, `inner class`, or `@RunWith(Enclosed::class)` patterns in newly generated tests.
- Search project's detekt has a `DoNotUsePropertyAccessInAssert` rule — use `hasSizeGreaterThan(0)` instead of `isNotEmpty()`
- **Scenario 7/7s surface compatibility:** Some endpoints (Search, Category Navigation in `layout`) early-return an empty response when `retailerToken` is null. Do not write Scenario 7/7s for these surfaces — check the reference table's "Scenario 7" column.

## Review Rules

When reviewing product experimentation test changes:

- [ ] Integration tests cover all applicable scenarios: 4 image scenarios + assignment scenarios matching the surface's assignment type (see reference table's "Assignment type" column)
- [ ] Client-side assignment surfaces: 2-3 assignment scenarios asserting on `settingsToAssignOnView` (Scenario 7 only if the surface supports anonymous access)
- [ ] Server-side assignment surfaces: 2-3 assignment scenarios asserting via `FakeSettingAssignmentRecorder` (Scenario 7s only if the surface supports anonymous access)
- [ ] Test class names end with `Test` (e.g., `{Surface}ProductExperimentationTest`) — not `*TestScenario`
- [ ] Different experiment types are in separate commented sections (e.g., `// DescriptionExperimentationTest scenarios`)
- [ ] Tests are flat: no `@Nested`, no `inner class`, and no `@RunWith(Enclosed::class)`
- [ ] Tests use `TestProductExperimentation.setupExperimentation()` or `setupExperimentationWithAssignment()` — not direct setting manipulation
- [ ] Server-side assignment tests use `setupExperimentationWithAssignment()` (not `setupExperimentation()`) so `FakeSettingAssignmentRecorder` captures assignments
- [ ] Each test method uses `// Arrange`, `// Act`, `// Assert` comments to structure the test body
- [ ] `@RunJobs` annotation present on test methods that require async job execution (search/layout surfaces always; monolith surfaces only if the flow involves async jobs — check existing tests for the surface)
- [ ] `settingsToAssignOnView` assertions (client-side) filter to PLQ settings only (non-PLQ settings may also be present)
- [ ] Suggestion model versions match the enabled experiment model versions
- [ ] For Fastly crop tests, Fastly suggestion is created on the image that will be the hero at display time
- [ ] Title experiment scenarios use `enableTitleModelVersions` / `controlTitleModelVersions` parameters and assert on the product name field (`name?.translated`)

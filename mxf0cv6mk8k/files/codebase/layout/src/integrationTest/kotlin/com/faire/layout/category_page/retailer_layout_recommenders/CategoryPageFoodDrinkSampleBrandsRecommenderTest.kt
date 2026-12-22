package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.address.getCountryGroups
import com.faire.brands.BrandEvent
import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.MEN_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.category_page.categoryPage
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SAMPLE_BRANDS
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
import com.faire.proto.data.LayoutElement.Type.SAMPLE_REQUEST_CAROUSEL
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.proto.languages.Language
import com.faire.proto.logging.BrandSurfaceContainer.CATEGORY_PRODUCT_RESULTS_SAMPLE_BRANDS_CAROUSEL
import com.faire.retailers.RetailerAudienceEvent
import com.faire.samples.CoreSamplesSettings.RETAILER_BRAND_MAX_SAMPLE_REQUESTS
import com.faire.samples.CoreSamplesSettings.RETAILER_MAX_MONTHLY_SAMPLE_REQUESTS
import com.faire.samples.CoreSamplesSettings.RETAILER_SAMPLES_PILOT_230124
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SAMPLE_LAYOUT_TYPES = setOf(SAMPLE_REQUEST_CAROUSEL, NO_OP_LAYOUT_ELEMENT)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class CategoryPageFoodDrinkSampleBrandsRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var browseLayoutHelpers: CategoryPageBrowseLayoutTestHelpers

    @Inject
    private lateinit var categoryPageLayoutGenerator: CategoryPageLayoutGenerator

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var recommenderTestUtils: RecommenderTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var eligibleDeuAndGbrBrands: List<BrandEvent>
    private lateinit var eligibleUsaBrands: List<BrandEvent>
    private lateinit var ineligibleBrandTokens: List<Token<BRAND>>
    private lateinit var eligibleDeuAndGbrBrandUser2: BrandEvent

    private lateinit var ausPilotRetailer: RetailerUserTester
    private lateinit var deuPilotRetailer: RetailerUserTester
    private lateinit var usaPilotRetailer: RetailerUserTester

    private lateinit var foodAndBeverageTreatmentRetailer: RetailerUserTester
    private lateinit var nonFoodAndBeverageRetailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        seedCategoryPaths()
        settingsMutator.writeConfiguration(RETAILER_SAMPLES_PILOT_230124) {
            segments {
                testSegment("Pilot") { directValue = true }
                default { directValue = false }
            }
        }

        val eligibleUsaBrandEvents = (1..5).map { score ->
            val brand = testSetupHelper.createBrand(
                name = "usa-eligible-$score",
                basedInCountry = Country.USA,
                basedInState = LegacyStateOrProvince.CA,
                basedInCity = "San Francisco",
                score = score.toLong(),
                isZipCodeProtectionEnabled = false,
            )
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
            )
            brand
        }

        eligibleDeuAndGbrBrands = (1..6).map { score ->
            val basedIn = if (score % 2 == 1) Country.DEU else Country.GBR
            val city = if (basedIn == Country.DEU) "Berlin" else "London"
            val brand = testSetupHelper.createBrand(
                name = "deu-gbr-eligible-$score",
                basedInCountry = basedIn,
                basedInState = null,
                basedInCity = city,
                score = score.toLong(),
                isZipCodeProtectionEnabled = false,
            )
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
            )
            brand
        }

        val ineligibleBrand1 = testSetupHelper.createBrand(
            name = "ineligible-jpn",
            basedInCountry = Country.JPN,
            score = 200L,
            isZipCodeProtectionEnabled = false,
        )
        testSetupHelper.createProductForBrand(
            brandToken = ineligibleBrand1.token,
            categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
        )

        val ineligibleBrand2 = testSetupHelper.createBrand(
            name = "ineligible-usa-wrong-taxonomy",
            basedInCountry = Country.USA,
            score = 200L,
            isZipCodeProtectionEnabled = false,
        )
        testSetupHelper.createProductForBrand(
            brandToken = ineligibleBrand2.token,
            categories = listOf("women|dresses"),
        )

        val ineligibleBrand3 = testSetupHelper.createBrand(
            name = "ineligible-no-samples",
            basedInCountry = Country.USA,
            score = 200L,
            isZipCodeProtectionEnabled = false,
        )
        testSetupHelper.createProductForBrand(
            brandToken = ineligibleBrand3.token,
            categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
        )

        ineligibleBrandTokens = listOf(ineligibleBrand1.token, ineligibleBrand2.token, ineligibleBrand3.token)

        eligibleUsaBrands = eligibleUsaBrandEvents
        eligibleDeuAndGbrBrandUser2 = eligibleDeuAndGbrBrands[2]

        usaPilotRetailer = retailerUserTesterFactory.create(country = Country.USA)
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 10L,
                token = usaPilotRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
            ),
        )
        settingsMutator.override(usaPilotRetailer.token, RETAILER_SAMPLES_PILOT_230124, "Pilot")
        testSetupHelper.updateRetailer(usaPilotRetailer.token) { it.copy(identityConfirmed = true) }

        deuPilotRetailer = retailerUserTesterFactory.create(
            country = Country.DEU,
            language = Language.DEU,
        )
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 10L,
                token = deuPilotRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
            ),
        )
        settingsMutator.override(deuPilotRetailer.token, RETAILER_SAMPLES_PILOT_230124, "Pilot")
        testSetupHelper.updateRetailer(deuPilotRetailer.token) { it.copy(identityConfirmed = true) }

        ausPilotRetailer = retailerUserTesterFactory.create(country = Country.AUS)
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 10L,
                token = ausPilotRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
            ),
        )
        settingsMutator.override(ausPilotRetailer.token, RETAILER_SAMPLES_PILOT_230124, "Pilot")
        testSetupHelper.updateRetailer(ausPilotRetailer.token) { it.copy(identityConfirmed = true) }

        foodAndBeverageTreatmentRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            retailerAudience = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
        )
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 10L,
                token = foodAndBeverageTreatmentRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
            ),
        )
        testSetupHelper.updateRetailer(foodAndBeverageTreatmentRetailer.token) { it.copy(identityConfirmed = true) }

        nonFoodAndBeverageRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            retailerAudience = RetailerAudienceInfo.RetailerCategory.OTHER,
        )
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 10L,
                token = nonFoodAndBeverageRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
            ),
        )
        testSetupHelper.updateRetailer(nonFoodAndBeverageRetailer.token) { it.copy(identityConfirmed = true) }

        settingsMutator.writeSingleValue(
            CATEGORY_PAGE_LAYOUT_CONFIGURATION,
            mapOf(FOOD_BEVERAGE_PATH_IDENTIFIER to listOf(CategoryPageFoodDrinkSampleBrandsRecommender::class.simpleName!!)),
        )

        setupSampleEligibleBrandsForSearch()
    }

    private fun seedCategoryPaths() {
        listOf(
            FOOD_BEVERAGE_PATH_IDENTIFIER,
            MEN_PATH_IDENTIFIER,
            "food_drink|baking",
            "food_drink|baking|cake_decorations",
            "food_drink|beverages",
            "food_drink|beverages|cocktail_mixes_elixirs",
        ).forEach { pathIdentifier ->
            val categoryTreeNode = testSetupHelper.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = pathIdentifier,
            )
            if (pathIdentifier == FOOD_BEVERAGE_PATH_IDENTIFIER) {
                testSetupHelper.createCategoryTreeNodeMetadata(
                    categoryTreeNodeToken = categoryTreeNode.token,
                    categoryGroup = CategoryGroup.FOOD_AND_BEVERAGE,
                    isAlcoholCategory = false,
                )
            }
            testSetupHelper.createNavigationTreeNode(
                nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                pathIdentifier = pathIdentifier,
                displayName = pathIdentifier,
                filters = setOf(),
            )
        }
    }

    private fun setupSampleEligibleBrandsForSearch() {
        val usaBrandTokens = eligibleUsaBrands.map { brand ->
            testSetupHelper.updateShopPreferencesAllowsSampleRequests(
                brandToken = brand.token,
                allowsSampleRequests = true,
            )
            brand.token
        }

        val deuAndGbrBrandTokens = eligibleDeuAndGbrBrands.map { brand ->
            testSetupHelper.updateShopPreferencesAllowsSampleRequests(
                brandToken = brand.token,
                allowsSampleRequests = true,
            )
            brand.token
        }

        // Intentionally keep ineligibleBrand3 disabled to preserve "ineligible-no-samples" behavior.
        testSetupHelper.updateShopPreferencesAllowsSampleRequests(
            brandToken = ineligibleBrandTokens[0], // ineligible-jpn (based in JPN, has products in food_drink)
            allowsSampleRequests = true,
        )
        testSetupHelper.updateShopPreferencesAllowsSampleRequests(
            brandToken = ineligibleBrandTokens[1], // ineligible-usa-wrong-taxonomy (based in USA, has products in women|dresses)
            allowsSampleRequests = true,
        )

        // Set up brands for USA retailers (filtered by NORTH_AMERICA country group)
        // Only include eligible USA brands - ineligible-usa-wrong-taxonomy has products in wrong category
        // and ineligible-jpn is not based in North America
        val usaCountryGroups = Country.USA.getCountryGroups()
        val usaFilterKeys = usaCountryGroups.map { SearchFilterKeys.basedInKey(it) }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
            brandTokens = usaBrandTokens,
            filterKeys = usaFilterKeys,
        )

        // Set up brands for DEU retailers (filtered by EUROPE and other European country groups)
        // Don't include any ineligible brands since none are based in Europe
        val deuCountryGroups = Country.DEU.getCountryGroups()
        val deuFilterKeys = deuCountryGroups.map { SearchFilterKeys.basedInKey(it) }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
            brandTokens = deuAndGbrBrandTokens,
            filterKeys = deuFilterKeys,
        )

        // AUS retailers will not get any brands since we don't set up data for OCEANIA/ANZ
    }

    @Test
    fun `do not show category page sample brands carousel if retailer is not enrolled in pilot and not food and beverage`() {
        refreshCategoryPage(usaPilotRetailer)

        settingsMutator.override(usaPilotRetailer.token, RETAILER_SAMPLES_PILOT_230124, "default")

        assertThat(usaPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }

        refreshCategoryPage(nonFoodAndBeverageRetailer)

        assertThat(nonFoodAndBeverageRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
    }

    @Test
    fun `do not show category page sample brands carousel if identity is not confirmed`() {
        for (retailer in setOf(usaPilotRetailer, foodAndBeverageTreatmentRetailer)) {
            testSetupHelper.updateRetailer(retailer.token) { it.copy(identityConfirmed = false) }

            refreshCategoryPage(retailer)

            assertThat(retailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
                .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        }
    }

    @Test
    fun `do not show category page sample brands carousel if retailer reaches brand max sample limit and does not have enough brands`() {
        for (retailer in setOf(usaPilotRetailer, foodAndBeverageTreatmentRetailer)) {
            settingsMutator.writeSingleValue(RETAILER_BRAND_MAX_SAMPLE_REQUESTS, 1)
            testSetupHelper.createAndSampleProducts(
                brandToken = eligibleUsaBrands[0].token,
                retailerToken = retailer.token,
            )

            refreshCategoryPage(retailer)

            assertThat(retailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
                .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        }
    }

    @Test
    fun `can show category page sample brands carousel if retailer reaches monthly limit`() {
        for (retailer in setOf(usaPilotRetailer, foodAndBeverageTreatmentRetailer)) {
            refreshCategoryPage(retailer)

            settingsMutator.writeSingleValue(RETAILER_BRAND_MAX_SAMPLE_REQUESTS, 2)
            settingsMutator.writeSingleValue(RETAILER_MAX_MONTHLY_SAMPLE_REQUESTS, 1)
            testSetupHelper.createSampleRequest(
                brandToken = eligibleUsaBrands[0].token,
                retailerToken = retailer.token,
            )

            assertThat(retailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
                .anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `warn if no enough recommended brands`() {
        refreshCategoryPage(ausPilotRetailer)
        refreshCategoryPage(deuPilotRetailer)
        refreshCategoryPage(usaPilotRetailer)
        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(
            TestWarningAppender.takeLastMessagesContaining("CategoryPageFoodDrinkSampleBrandsRecommender").last(),
        ).isEqualTo(
            "CategoryPageFoodDrinkSampleBrandsRecommender does not have enough recommended brands for " +
                "${ausPilotRetailer.token.id} in food_drink",
        )

        assertThat(ausPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }

        assertThat(deuPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }
        assertThat(usaPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }

        assertThat(foodAndBeverageTreatmentRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }
    }

    @Test
    fun `show category page sample brands carousel`() {
        refreshCategoryPage(usaPilotRetailer)

        assertThat(usaPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }

        assertThat(usaPilotRetailer.categoryPage(WOMEN_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        assertThat(usaPilotRetailer.categoryPage(MEN_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        assertThat(usaPilotRetailer.categoryPage("food_drink|baking").layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        assertThat(usaPilotRetailer.categoryPage("food_drink|baking|cake_decorations").layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        assertThat(usaPilotRetailer.categoryPage("food_drink|beverages").layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        assertThat(usaPilotRetailer.categoryPage("food_drink|beverages|cocktail_mixes_elixirs").layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        assertThat(foodAndBeverageTreatmentRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements)
            .anyMatch { it.type == SAMPLE_REQUEST_CAROUSEL }

        assertThat(foodAndBeverageTreatmentRetailer.categoryPage(WOMEN_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
        assertThat(foodAndBeverageTreatmentRetailer.categoryPage(MEN_PATH_IDENTIFIER).layoutElements)
            .noneMatch { it.type in SAMPLE_LAYOUT_TYPES }
    }

    @Test
    fun `category page sample brands carousel data - pilot`() {
        settingsMutator.writeSingleValue(RETAILER_MAX_MONTHLY_SAMPLE_REQUESTS, 35)

        recommenderTestUtils.setUpRetailerAndBrandRankerFeatures(
            retailer = usaPilotRetailer,
            brandTokens = eligibleUsaBrands.map { it.token.id } + ineligibleBrandTokens.map { it.id },
            shouldShowReversedOutput = true,
            defaultSimilarityIndex = 3,
        )

        refreshCategoryPage(usaPilotRetailer)

        val layoutElements = usaPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements

        assertThat(layoutElements).noneMatch { it.type == NO_OP_LAYOUT_ELEMENT }

        with(layoutElements.single { it.type == SAMPLE_REQUEST_CAROUSEL }) {
            assertThat(mainText).isEqualTo("Hungry for samples? Try new brands for free")
            assertThat(displayPage).isEqualTo(CATEGORY_PAGE)
            assertThat(categoryPageIdentifier).isEqualTo(FOOD_BEVERAGE_PATH_IDENTIFIER)
            assertThat(priority).isEqualTo(SAMPLE_BRANDS)
            assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
            assertThat(descriptionText)
                .isEqualTo("Sample up to 35 brands per month to taste popular products before you place an order.")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(ctaLink).isEqualTo("/sample-with-food-and-beverage")
            assertThat(onClickEventName).isEqualTo(CategoryPageFoodDrinkSampleBrandsRecommender.getOnClickEventName(FOOD_BEVERAGE_PATH_IDENTIFIER))
            assertThat(retailerIdentifier).isEqualTo(usaPilotRetailer.token.id)
            assertThat(backgroundColor).isEqualTo("#F6EEE4")

            val brandTiles = layoutElementData.mapNotNullToSet { it.brandTile!! }
            assertThat(brandTiles.map { it.token to it.name }).containsExactly(
                eligibleUsaBrands[4].token.id to eligibleUsaBrands[4].name,
                eligibleUsaBrands[2].token.id to eligibleUsaBrands[2].name,
                eligibleUsaBrands[1].token.id to eligibleUsaBrands[1].name,
                eligibleUsaBrands[0].token.id to eligibleUsaBrands[0].name,
                eligibleUsaBrands[3].token.id to eligibleUsaBrands[3].name,
            )
            assertThat(brandTiles.mapNotNull { it.profileImage }).hasSameSizeAs(eligibleUsaBrands)
            assertThat(brandTiles.mapNotNull { it.profileImage!!.url!! })
                .allMatch { it.startsWith("https://cdn.faire.com/brands/squared-images") }
            assertThat(brandTiles.mapNotNullToSet { it.brandPromoString }.single()).isEqualTo("Request sample")
            val impressionIds = brandTiles.mapNotNull { it.impressionId }
            assertThat(impressionIds).hasSameSizeAs(eligibleUsaBrands)
            assertThat(impressionIds).doesNotHaveDuplicates()
        }
    }

    @Test
    fun `category page sample brands carousel data - mobile app`() {
        recommenderTestUtils.setUpRetailerAndBrandRankerFeatures(
            retailer = usaPilotRetailer,
            brandTokens = eligibleUsaBrands.map { it.token.id },
        )

        refreshCategoryPage(usaPilotRetailer)

        actionScopedRequestInformationProvider.asMobileClient(appVersion = "23.7.0") {
            val layoutElements = usaPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements

            assertThat(layoutElements).noneMatch { it.type == NO_OP_LAYOUT_ELEMENT }

            with(layoutElements.single { it.type == SAMPLE_REQUEST_CAROUSEL }) {
                assertThat(mainText).isEqualTo("Hungry for samples? Try new brands for free")
                assertThat(displayPage).isEqualTo(CATEGORY_PAGE)
                assertThat(categoryPageIdentifier).isEqualTo(FOOD_BEVERAGE_PATH_IDENTIFIER)
                assertThat(priority).isEqualTo(SAMPLE_BRANDS)
                assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
                assertThat(descriptionText)
                    .isEqualTo("Sample up to 10 brands per month to taste popular products before you place an order.")
                assertThat(ctaText).isEqualTo("Learn more")
                assertThat(ctaLink).isEqualTo("https://www.faire.com/support/articles/12284292264475")
                assertThat(onClickEventName).isEqualTo(CategoryPageFoodDrinkSampleBrandsRecommender.getOnClickEventName(FOOD_BEVERAGE_PATH_IDENTIFIER))
                assertThat(retailerIdentifier).isEqualTo(usaPilotRetailer.token.id)
                assertThat(backgroundColor).isEqualTo("#F6EEE4")

                val brandTiles = layoutElementData.mapNotNullToSet { it.brandTile!! }
                assertThat(brandTiles.map { it.token to it.name }).containsExactly(
                    eligibleUsaBrands[0].token.id to eligibleUsaBrands[0].name,
                    eligibleUsaBrands[1].token.id to eligibleUsaBrands[1].name,
                    eligibleUsaBrands[3].token.id to eligibleUsaBrands[3].name,
                    eligibleUsaBrands[4].token.id to eligibleUsaBrands[4].name,
                    eligibleUsaBrands[2].token.id to eligibleUsaBrands[2].name,
                )
                assertThat(brandTiles.mapNotNull { it.profileImage }).hasSameSizeAs(eligibleUsaBrands)
                assertThat(brandTiles.mapNotNull { it.profileImage!!.url!! })
                    .allMatch { it.startsWith("https://cdn.faire.com/brands/squared-images") }
                assertThat(brandTiles.mapNotNullToSet { it.brandPromoString }.single()).isEqualTo("Request sample")
            }
        }
    }

    @Test
    fun `category page sample brands carousel data - DEU`() {
        recommenderTestUtils.setUpRetailerAndBrandRankerFeatures(
            retailer = deuPilotRetailer,
            brandTokens = eligibleDeuAndGbrBrands.map { it.token.id } + ineligibleBrandTokens.map { it.id },
            defaultSimilarityIndex = 4,
        )

        refreshCategoryPage(deuPilotRetailer)

        testSetupHelper.updateShopPreferencesAllowsSampleRequests(
            brandToken = eligibleDeuAndGbrBrandUser2.token,
            allowsSampleRequests = false,
        )

        val layoutElements = deuPilotRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements

        assertThat(layoutElements).noneMatch { it.type == NO_OP_LAYOUT_ELEMENT }

        with(layoutElements.single { it.type == SAMPLE_REQUEST_CAROUSEL }) {
            assertThat(mainText).isEqualTo(
                stringTranslator.get(GERMAN, "layout.sample_brands_category_page_carousel.main_text"),
            )
            assertThat(displayPage).isEqualTo(CATEGORY_PAGE)
            assertThat(categoryPageIdentifier).isEqualTo(FOOD_BEVERAGE_PATH_IDENTIFIER)
            assertThat(priority).isEqualTo(SAMPLE_BRANDS)
            assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
            assertThat(descriptionText).isEqualTo(
                stringTranslator.get(
                    GERMAN,
                    "layout.sample_brands_category_page_carousel.description_text",
                    settings.get(RETAILER_MAX_MONTHLY_SAMPLE_REQUESTS),
                ),
            )
            assertThat(ctaText).isEqualTo(
                stringTranslator.get(GERMAN, "layout.sample_brands_category_page_carousel.cta_text"),
            )
            assertThat(ctaLink).isEqualTo("/sample-with-food-and-beverage")
            assertThat(onClickEventName).isEqualTo(CategoryPageFoodDrinkSampleBrandsRecommender.getOnClickEventName(FOOD_BEVERAGE_PATH_IDENTIFIER))
            assertThat(retailerIdentifier).isEqualTo(deuPilotRetailer.token.id)
            assertThat(backgroundColor).isEqualTo("#F6EEE4")

            val brandTiles = layoutElementData.mapNotNullToSet { it.brandTile!! }
            assertThat(brandTiles.map { it.token to it.name }).containsExactly(
                eligibleDeuAndGbrBrands[0].token.id to eligibleDeuAndGbrBrands[0].name,
                eligibleDeuAndGbrBrands[1].token.id to eligibleDeuAndGbrBrands[1].name,
                eligibleDeuAndGbrBrands[3].token.id to eligibleDeuAndGbrBrands[3].name,
                eligibleDeuAndGbrBrands[5].token.id to eligibleDeuAndGbrBrands[5].name,
                eligibleDeuAndGbrBrands[4].token.id to eligibleDeuAndGbrBrands[4].name,
            )
            assertThat(brandTiles.mapNotNull { it.profileImage }.size).isEqualTo(eligibleDeuAndGbrBrands.size - 1)
            assertThat(brandTiles.mapNotNull { it.profileImage!!.url!! })
                .allMatch { it.startsWith("https://cdn.faire.com/brands/squared-images") }
            assertThat(brandTiles.mapNotNullToSet { it.brandPromoString }.single())
                .isEqualTo(stringTranslator.get(GERMAN, "layout.sample_brands_homepage_carousel.tile_cta_text"))
        }
    }

    @Test
    fun `category page sample brands carousel data - sample v2 treatment`() {
        recommenderTestUtils.setUpRetailerAndBrandRankerFeatures(
            retailer = foodAndBeverageTreatmentRetailer,
            brandTokens = eligibleUsaBrands.map { it.token.id } + ineligibleBrandTokens.map { it.id },
            shouldShowReversedOutput = true,
            defaultSimilarityIndex = 3,
        )

        refreshCategoryPage(foodAndBeverageTreatmentRetailer)

        val layoutElements = foodAndBeverageTreatmentRetailer.categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements

        assertThat(layoutElements).noneMatch { it.type == NO_OP_LAYOUT_ELEMENT }

        with(layoutElements.single { it.type == SAMPLE_REQUEST_CAROUSEL }) {
            assertThat(mainText).isEqualTo("Hungry for samples? Try new brands for free")
            assertThat(displayPage).isEqualTo(CATEGORY_PAGE)
            assertThat(categoryPageIdentifier).isEqualTo(FOOD_BEVERAGE_PATH_IDENTIFIER)
            assertThat(priority).isEqualTo(SAMPLE_BRANDS)
            assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
            assertThat(descriptionText)
                .isEqualTo("Sample up to 10 brands per month to taste popular products before you place an order.")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(ctaLink).isEqualTo("/sample-with-food-and-beverage")
            assertThat(onClickEventName).isEqualTo(CategoryPageFoodDrinkSampleBrandsRecommender.getOnClickEventName(FOOD_BEVERAGE_PATH_IDENTIFIER))
            assertThat(retailerIdentifier).isEqualTo(foodAndBeverageTreatmentRetailer.token.id)
            assertThat(backgroundColor).isEqualTo("#F6EEE4")
            val brandTiles = layoutElementData.mapNotNullToSet { it.brandTile!! }
            assertThat(brandTiles.map { it.token to it.name }).containsExactly(
                eligibleUsaBrands[4].token.id to eligibleUsaBrands[4].name,
                eligibleUsaBrands[2].token.id to eligibleUsaBrands[2].name,
                eligibleUsaBrands[1].token.id to eligibleUsaBrands[1].name,
                eligibleUsaBrands[0].token.id to eligibleUsaBrands[0].name,
                eligibleUsaBrands[3].token.id to eligibleUsaBrands[3].name,
            )
            assertThat(brandTiles.mapNotNull { it.profileImage }).hasSameSizeAs(eligibleUsaBrands)
            assertThat(brandTiles.mapNotNull { it.profileImage!!.url!! })
                .allMatch { it.startsWith("https://cdn.faire.com/brands/squared-images") }
            assertThat(brandTiles.mapNotNullToSet { it.brandPromoString }.single()).isEqualTo("Request sample")
        }
    }

    @Test
    fun `responsive tiles per slide is populated on sdui carousel component`() {
        refreshCategoryPage(usaPilotRetailer)

        with(
            browseLayoutHelpers.getSduiCategoryPageViewLayout(
                retailer = usaPilotRetailer,
                pathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
            ).getComponents()
                .single { it.loggingData?.componentName == "category_page_sample_brands_carousel_food_drink" }
                .carouselComponent!!,
        ) {
            val tilesPerSlide = style!!
                .tileWidth!!
                .fractional!!
                .responsiveTilesPerSlide!!
            assertThat(tilesPerSlide.mobileAndAbove).isEqualTo(2f)
            assertThat(tilesPerSlide.tabletAndAbove).isEqualTo(4f)
            assertThat(tilesPerSlide.desktopAndAbove).isEqualTo(5f)
            assertThat(tilesPerSlide.xLargeAndAbove).isEqualTo(6f)
            assertThat(tiles).hasSize(5)
        }
    }

    @Test
    fun `impression request and brand impressions are recorded with impression ids for sdui carousel`() {
        refreshCategoryPage(usaPilotRetailer)
        impressionTester.clear()

        val carousel = browseLayoutHelpers.getSduiCategoryPageViewLayout(
            retailer = usaPilotRetailer,
            pathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
        ).getComponents()
            .single { it.loggingData?.componentName == "category_page_sample_brands_carousel_food_drink" }
            .carouselComponent!!

        val tileImpressionIds = carousel.tiles.mapNotNull { it.brandTile?.brand?.impressionId }
        assertThat(tileImpressionIds).hasSameSizeAs(carousel.tiles)
        assertThat(tileImpressionIds).allMatch { it.isNotBlank() }
        assertThat(tileImpressionIds).doesNotHaveDuplicates()

        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.requestId).isNotBlank()
        assertThat(impressionRequest.brandSurfaceContainers).contains(CATEGORY_PRODUCT_RESULTS_SAMPLE_BRANDS_CAROUSEL.name)

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions.map { it.dataFetchCandidateId })
            .containsExactlyInAnyOrderElementsOf(tileImpressionIds)
        assertThat(brandImpressions)
            .allMatch { it.brandSurfaceContainer == CATEGORY_PRODUCT_RESULTS_SAMPLE_BRANDS_CAROUSEL }
        assertThat(brandImpressions)
            .allMatch { it.requestId == impressionRequest.requestId }
    }

    private fun refreshCategoryPage(retailer: RetailerUserTester) {
        retailer.inSession {
            categoryPageLayoutGenerator.generateLayoutElements(
                identifier = retailer.token.id,
                isAsyncGeneration = false,
            )
        }
    }
}

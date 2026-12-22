package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.address.getCountryGroups
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.MEN_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.category_page.categoryPage
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.DateFormatter
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.retailers.RetailerAudienceEvent
import com.faire.samples.SampleRequestEvent
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach

internal abstract class CategoryPageBuyFromSamplesRecommenderTestBase {
    @Inject
    protected lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    protected lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    protected lateinit var browseLayoutHelpers: CategoryPageBrowseLayoutTestHelpers

    @Inject
    protected lateinit var categoryPageLayoutGenerator: CategoryPageLayoutGenerator

    @Inject
    protected lateinit var clock: TestClock

    @Inject
    protected lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    protected lateinit var eventBus: TestEventBus

    @Inject
    protected lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    protected lateinit var stringTranslator: StringTranslator

    @Inject
    protected lateinit var moneyFormatter: MoneyFormatter

    @Inject
    protected lateinit var dateFormatter: DateFormatter

    @Inject
    protected lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    protected lateinit var settingsMutator: SettingsMutator

    @Inject
    protected lateinit var testSetupHelper: TestSetupHelper

    @Inject
    protected lateinit var searchServiceClient: TestSearchServiceClient

    protected lateinit var foodAndBeverageTreatmentRetailer: RetailerUserTester
    protected lateinit var foodAndBeverageControlRetailer: RetailerUserTester
    protected lateinit var nonFoodAndBeverageRetailer: RetailerUserTester
    protected lateinit var brandUsers: List<BrandEvent>
    protected lateinit var sampledBrands: List<Token<BRAND>>
    protected lateinit var sampledProducts: List<Token<PRODUCT>>
    protected lateinit var sampledBrand1ProductToken: Token<PRODUCT>
    protected lateinit var allBrand0SampledProductTokens: List<Token<PRODUCT>>
    protected lateinit var brandNotSampledFromProduct: ProductEvent
    protected lateinit var deliveredSampleRequestFromTestRetailerToBrand2Token: Token<SAMPLE_REQUEST>
    protected lateinit var brandNotSampledFromUser: BrandEvent
    protected lateinit var sampledProduct: ProductEvent

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        seedCategoryPaths()
        brandUsers = (1..3).map { testSetupHelper.createBrand(name = "buy-from-samples-brand-$it") }
        val productsFromBrand0 = (1..2).map {
            testSetupHelper.createProductForBrand(
                brandToken = brandUsers[0].token,
                categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
            )
        }
        val prepackBase = testSetupHelper.createProductForBrand(
            brandToken = brandUsers[0].token,
            categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
        )
        val prepackOptions = testSetupHelper.createVariationMapAndOptions(
            productToken = prepackBase.token,
            brandToken = brandUsers[0].token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = "Size",
                    values = listOf("S", "M"),
                ),
            ),
        )
        testSetupHelper.createPrepackForProductOptions(
            productEvent = prepackBase,
            optionsAndQuantities = listOf(
                prepackOptions[0].token to 1L,
                prepackOptions[1].token to 1L,
            ),
        )
        val productsFromBrand1 = (1..3).map {
            testSetupHelper.createProductForBrand(
                brandToken = brandUsers[1].token,
                categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
            )
        }
        brandNotSampledFromProduct = testSetupHelper.createProductForBrand(
            brandToken = brandUsers[2].token,
            categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
        )
        allBrand0SampledProductTokens = productsFromBrand0.map { it.token } + listOf(prepackBase.token)

        foodAndBeverageTreatmentRetailer = retailerUserTesterFactory.create(
            retailerAudience = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
        )
        testSetupHelper.updateRetailer(foodAndBeverageTreatmentRetailer.token) {
            it.copy(identityConfirmed = true)
        }
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 1L,
                token = foodAndBeverageTreatmentRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
            ),
        )
        foodAndBeverageControlRetailer = retailerUserTesterFactory.create(
            retailerAudience = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
        )
        testSetupHelper.updateRetailer(foodAndBeverageControlRetailer.token) {
            it.copy(identityConfirmed = true)
        }
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 1L,
                token = foodAndBeverageControlRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
            ),
        )
        nonFoodAndBeverageRetailer = retailerUserTesterFactory.create(
            retailerAudience = RetailerAudienceInfo.RetailerCategory.OTHER,
        )
        testSetupHelper.updateRetailer(nonFoodAndBeverageRetailer.token) {
            it.copy(identityConfirmed = true)
        }
        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 1L,
                token = nonFoodAndBeverageRetailer.token,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.OTHER,
            ),
        )

        createDeliveredSample(
            retailer = foodAndBeverageTreatmentRetailer,
            brandToken = brandUsers[0].token,
            productTokens = productsFromBrand0.map { it.token } + listOf(prepackBase.token),
        )
        val deliveredSampleRequestFromTreatmentRetailerToBrand1 = createDeliveredSample(
            retailer = foodAndBeverageTreatmentRetailer,
            brandToken = brandUsers[1].token,
            productTokens = listOf(productsFromBrand1[0].token),
        )

        deliveredSampleRequestFromTestRetailerToBrand2Token = deliveredSampleRequestFromTreatmentRetailerToBrand1.token
        sampledBrand1ProductToken = productsFromBrand1[0].token

        val prospectInviteBrand = brandUsers[0]
        createDeliveredSample(
            retailer = foodAndBeverageControlRetailer,
            brandToken = prospectInviteBrand.token,
            productTokens = productsFromBrand0.map { it.token } + listOf(prepackBase.token),
        )
        createDeliveredSample(
            retailer = nonFoodAndBeverageRetailer,
            brandToken = prospectInviteBrand.token,
            productTokens = productsFromBrand0.map { it.token } + listOf(prepackBase.token),
        )

        sampledBrands = brandUsers.take(2).map { it.token }
        sampledProducts = (
            productsFromBrand0.map { it.token } +
                prepackBase.token +
                sampledBrand1ProductToken
            )
        brandNotSampledFromUser = brandUsers[2]
        testSetupHelper.updateShopPreferencesAllowsSampleRequests(
            brandToken = brandNotSampledFromUser.token,
            allowsSampleRequests = true,
        )
        sampledProduct = productsFromBrand0[0]

        assertThat(sampledProducts).doesNotContain(brandNotSampledFromProduct.token)
        assertThat(sampledBrands).doesNotContain(brandNotSampledFromUser.token)

        setupRequiredToGenerateSampleBrandsCarousel()

        settingsMutator.writeSingleValue(
            CATEGORY_PAGE_LAYOUT_CONFIGURATION,
            mapOf(
                FOOD_BEVERAGE_PATH_IDENTIFIER to listOf(
                    CategoryPageBuyFromSamplesSduiRecommenderV2::class.simpleName!!,
                    CategoryPageFoodDrinkSampleBrandsRecommender::class.simpleName!!,
                ),
            ),
        )
    }

    protected fun setupRequiredToGenerateSampleBrandsCarousel() {
        val sampleBrands = (1..5).map { score ->
            val brand = testSetupHelper.createBrand(
                name = "sample-brands-$score",
                basedInCountry = Country.USA,
                basedInState = LegacyStateOrProvince.CA,
                basedInCity = "San Francisco",
                isZipCodeProtectionEnabled = false,
                score = score.toLong(),
            )
            testSetupHelper.updateShopPreferencesAllowsSampleRequests(
                brandToken = brand.token,
                allowsSampleRequests = true,
            )
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                categories = listOf(FOOD_BEVERAGE_PATH_IDENTIFIER),
            )
            brand.token
        }
        // Set up brands for USA retailers (filtered by NORTH_AMERICA country group)
        val usaCountryGroups = Country.USA.getCountryGroups()
        val usaFilterKeys = usaCountryGroups.map { SearchFilterKeys.basedInKey(it) }
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
            brandTokens = sampleBrands,
            filterKeys = usaFilterKeys,
        )
    }

    protected fun seedCategoryPaths() {
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = testSetupHelper.createCategoryTreeNode(
                pathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
                englishDisplayName = FOOD_BEVERAGE_PATH_IDENTIFIER,
            ).token,
            categoryGroup = CategoryTreeNodeMetadata.CategoryGroup.FOOD_AND_BEVERAGE,
            isAlcoholCategory = false,
        )
        listOf(
            MEN_PATH_IDENTIFIER,
            "food_drink|baking",
            "food_drink|baking|cake_decorations",
            "food_drink|beverages",
            "food_drink|beverages|cocktail_mixes_elixirs",
        ).forEach { pathIdentifier ->
            testSetupHelper.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = pathIdentifier,
            )
            testSetupHelper.createNavigationTreeNode(
                nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                pathIdentifier = pathIdentifier,
                displayName = pathIdentifier,
                filters = setOf(),
            )
        }
    }

    protected fun createDeliveredSample(
        retailer: RetailerUserTester,
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    ): SampleRequestEvent {
        val sampleRequestToken = Token.generate<SAMPLE_REQUEST>()
        val now = clock.currentDateTime()
        val event = SampleRequestEvent(
            version = 1L,
            token = sampleRequestToken,
            brandToken = brandToken,
            retailerToken = retailer.token,
            userToken = Token.generate<USER>(),
            createdAt = now,
            updatedAt = now,
            state = SampleRequestEvent.State.DELIVERED,
            deliveredAt = now,
            lovedIt = null,
        )
        eventBus.simulatePublish(event)
        for (productToken in productTokens) {
            testSetupHelper.createSampleRequestProduct(sampleRequestToken, productToken)
        }
        return event
    }

    protected fun refreshCategoryPage(retailer: RetailerUserTester) {
        retailer.inSession {
            categoryPageLayoutGenerator.generateLayoutElements(
                identifier = retailer.token.id,
                isAsyncGeneration = false,
            )
        }
    }

    protected fun assertLayoutElementGeneratedForRetailer(retailer: RetailerUserTester, expected: Boolean) {
        val exists = retailer
            .categoryPage(FOOD_BEVERAGE_PATH_IDENTIFIER).layoutElements
            .any { element ->
                element.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL &&
                    (element.type == LayoutElement.Type.BUY_FROM_SAMPLES_CAROUSEL || element.type == PRODUCT_TILE_CAROUSEL)
            }
        assertThat(exists).isEqualTo(expected)
    }
}

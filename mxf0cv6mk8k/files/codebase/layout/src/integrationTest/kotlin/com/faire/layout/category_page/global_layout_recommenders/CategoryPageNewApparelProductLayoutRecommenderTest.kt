package com.faire.layout.category_page.global_layout_recommenders

import com.faire.address.Country
import com.faire.category.CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_OUTERWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_2_ACTIVEWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_2_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_OUTERWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.category.navigation.NavigationTreeSetting.APPAREL_RETAILERS_ON_CORE_TREE_XP_261117
import com.faire.common.DateTimes
import com.faire.common.getTimestamp
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.OnClickEventNames.APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.carouselCopy
import com.faire.layout.carouselProductTokens
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.promotional_events.PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup.APPAREL
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.UserMilestone
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.search.apparel.RetailerApparelPricePointDynamoBackedDataProvider
import com.faire.search.apparel.RetailerApparelPricePointInfoProvider
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageNewApparelProductLayoutRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerApparelPricePointDynamoBackedDataProvider: RetailerApparelPricePointDynamoBackedDataProvider

    @Inject
    private lateinit var trendingC3sByC2DynamoBackedDataProvider: TrendingC3sByC2DynamoBackedDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailer: RetailerUserTester
    private lateinit var apparelRetailer: RetailerUserTester
    private lateinit var midPricePointPlusApparelRetailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, false)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        retailer = retailerUserTesterFactory.create()
        apparelRetailer = retailerUserTesterFactory.create()
        midPricePointPlusApparelRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(retailerToken = apparelRetailer.token, storeType = CLOTHING_STORE.value)
        testSetupHelper.createStyleQuiz(retailerToken = midPricePointPlusApparelRetailer.token, storeType = CLOTHING_STORE.value)
        setupCategoryPageLayoutConfiguration()

        createBaseCategoryNodesOnly()

        setUpProducts()

        dataProviderTester.insertIntoDynamo(
            retailerApparelPricePointDynamoBackedDataProvider,
            mapOf(
                midPricePointPlusApparelRetailer.token.id to
                    RetailerApparelPricePointInfoProvider.RetailerPricePointInfo(
                        isMidPricePoint = true,
                        isMidPricePointHighConfidence = true,
                    ),
            ),
        )

        testSetupHelper.createRetailerMilestone(
            retailerToken = retailer.token,
            retailerMilestone = UserMilestone.RetailerMilestone.SHOWROOM_APPAREL_C2_TITLE_BANNER_DISMISSED,
            count = 0,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can only see apparel new products carousel on apparel C3 categories`() {
        runGlobalLayoutCalculator()

        assertThat(apparelRetailer.getApparelNewProductsCarousel(APPAREL_PATH_IDENTIFIER)).isNull()
        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_PATH_IDENTIFIER)).isNull()
        assertThat(retailer.getApparelNewProductsCarousel("home_living|bedding")).isNull()
        assertThat(retailer.getApparelNewProductsCarousel("home_living|bedding|pillows")).isNull()
        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER)).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `apparel retailer sees apparel new products carousel on core apparel C3 categories in treatment`() {
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, true)
        runGlobalLayoutCalculator()

        assertThat(apparelRetailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER)).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `cannot see apparel new products carousel when there is an event going on`() {
        runGlobalLayoutCalculator()

        val promotionalEvent = testSetupHelper.createPromotionalEvent(
            insiderEarlyAccessStartAt = DateTime(2022, 7, 17, 4, 0, 0, DateTimes.PACIFIC_TIMEZONE),
            marketListLaunchTime = DateTime(2022, 7, 17, 6, 0, 0, DateTimes.PACIFIC_TIMEZONE),
            preComputeHomepageLaunchTime = DateTime(2022, 7, 17, 8, 0, 0, DateTimes.PACIFIC_TIMEZONE),
            startAt = DateTime(2022, 7, 18, 4, 0, 0, DateTimes.PACIFIC_TIMEZONE),
            endAt = DateTime(2022, 7, 23, 3, 59, 59, 0, DateTimes.PACIFIC_TIMEZONE),
        )
        settingsMutator.writeSingleValue(
            setting = ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
            value = listOf(
                promotionalEvent.copy(
                    brandPortalLaunchTime = DateTime(2022, 7, 17, 5, 0, 0, DateTimes.PACIFIC_TIMEZONE).getTimestamp(),
                    retailerPreShowLaunchTime = DateTime(2022, 7, 17, 7, 0, 0, DateTimes.PACIFIC_TIMEZONE).getTimestamp(),
                ),
            ),
        )

        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER)).isNotNull()

        clock.setNow(DateTime(promotionalEvent.startAt!! + TimeUnit.HOURS.toMillis(2)))
        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `cannot see apparel new products carousel when there is a TOP placement banner`() {
        val dressesPathIdentifier = "$WOMEN_APPAREL_2_PATH_IDENTIFIER|dresses"
        val c3CategoryPathIdentifiers = listOf(
            WOMEN_APPAREL_2_ACTIVEWEAR_PATH_IDENTIFIER,
            WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER,
            dressesPathIdentifier,
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC3sByC2DynamoBackedDataProvider,
            keyToValue = mapOf(
                TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key(
                    retailerToken = retailer.token.id,
                    pathIdentifier = WOMEN_APPAREL_2_PATH_IDENTIFIER,
                ) to c3CategoryPathIdentifiers,
            ),
        )
        addC2ToC3BannerC3Images(c3CategoryPathIdentifiers)

        runGlobalLayoutCalculator()

        // The C2-to-C3 visual navigation occupies a top placement here, so finalAdjustment suppresses
        // the apparel carousel on the C2 page.
        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_PATH_IDENTIFIER)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check content of apparel new products carousel`() {
        runGlobalLayoutCalculator()

        with(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER)!!) {
            assertThat(carouselCopy()["title"]).isEqualTo("New Products in Outerwear 2")
            assertThat(loggingData?.componentName).isEqualTo(APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME)
            assertThat(carouselComponent).isNotNull()
            assertThat(carouselProductTokens()).hasSize(16)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hide carousel when there are less than 3 products`() {
        runGlobalLayoutCalculator()

        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER)).isNotNull()
        assertThat(retailer.getApparelNewProductsCarousel(WOMEN_APPAREL_2_ACTIVEWEAR_PATH_IDENTIFIER)).isNull()
    }

    private fun createBaseCategoryNodesOnly() {
        // Create category tree nodes and navigation nodes using the proper testSetupHelper method
        val nodesToCreate = listOf(
            Triple(WOMEN_APPAREL_2_PATH_IDENTIFIER, "Apparel 2", WOMEN_PATH_IDENTIFIER) to 2,
            Triple(WOMEN_APPAREL_2_ACTIVEWEAR_PATH_IDENTIFIER, "Activewear 2", WOMEN_APPAREL_2_PATH_IDENTIFIER) to 3,
            Triple(WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER, "Outerwear 2", WOMEN_APPAREL_2_PATH_IDENTIFIER) to 3,
            Triple("$WOMEN_APPAREL_2_PATH_IDENTIFIER|dresses", "Dresses 2", WOMEN_APPAREL_2_PATH_IDENTIFIER) to 3,
        )

        // First, create/update category tree nodes
        for ((nodeInfo, treeLevel) in nodesToCreate) {
            val (pathIdentifier, displayName, parentPath) = nodeInfo

            val existingCategory = testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(pathIdentifier)
            val categoryNode = if (existingCategory == null) {
                testSetupHelper.createCategoryTreeNode(
                    pathIdentifier = pathIdentifier,
                    englishDisplayName = displayName,
                    parentNodePathIdentifier = parentPath,
                    treeLevel = treeLevel,
                    withLocaleKeysForLocalizedData = setOf(ENGLISH),
                )
            } else {
                testSetupHelper.serviceEventFixture.updateCategoryTreeNode(existingCategory.token) { event ->
                    event.copy(
                        active = true,
                        deleted = false,
                        pathIdentifier = pathIdentifier,
                        englishDisplayName = displayName,
                        treeLevel = treeLevel,
                    )
                }
            }
            testSetupHelper.createCategoryTreeNodeMetadata(
                categoryTreeNodeToken = categoryNode.token,
                categoryGroup = APPAREL,
                isAlcoholCategory = false,
            )
        }
    }

    private fun addC2ToC3BannerC3Images(c3CategoryPathIdentifiers: List<String>) {
        for ((index, c3) in c3CategoryPathIdentifiers.withIndex()) {
            val node = testSetupHelper.serviceEventFixture.getCategoryTreeNode(c3)
            testSetupHelper.serviceEventFixture.updateCategoryTreeNode(node.token) { event ->
                event.copy(
                    images = event.images + setOf(
                        Image(
                            url = "https://cdn.faire.com/images/$index-square.jpg",
                            tags = listOf("square_category_tiles"),
                        ),
                        Image(
                            url = "https://cdn.faire.com/images/$index-portrait.jpg",
                            tags = listOf("portrait_category_tiles"),
                        ),
                    ),
                )
            }
        }
    }

    private fun setUpProducts() {
        val usMidPricePointBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)
        val canMidPricePointBrand = testSetupHelper.createBrand(basedInCountry = Country.CAN)

        testSetupHelper.setBrandAudience(usMidPricePointBrand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.setBrandAudience(canMidPricePointBrand.token, isElevatedMidPricePointPlus = true)

        val womenOuterwearProducts = (1..16).map {
            testSetupHelper.createProductForBrand(
                brandToken = canMidPricePointBrand.token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "MPP+ women outerwear product",
            )
        }

        listOf("showroom|women", "showroom|women|outerwear").forEach { categoryPathIdentifier ->
            searchServiceClient.overrideProducts(
                categoryPathIdentifier = categoryPathIdentifier,
                filterKeys = listOf(),
                results = womenOuterwearProducts.map { it.token },
            )
            searchServiceClient.overrideProducts(
                categoryPathIdentifier = categoryPathIdentifier,
                results = womenOuterwearProducts.map { it.token },
                onlyNewProducts = true,
            )
        }

        listOf(
            WOMEN_APPAREL_OUTERWEAR_PATH_IDENTIFIER,
            WOMEN_APPAREL_2_PATH_IDENTIFIER,
            WOMEN_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER,
            APPAREL_WOMENS_APPAREL_OUTERWEAR_PATH_IDENTIFIER,
            APPAREL_WOMENS_APPAREL_2_OUTERWEAR_PATH_IDENTIFIER,
        ).forEach { categoryPathIdentifier ->
            searchServiceClient.overrideProducts(
                categoryPathIdentifier = categoryPathIdentifier,
                results = womenOuterwearProducts.map { it.token },
                onlyNewProducts = true,
            )
        }
    }

    private fun runGlobalLayoutCalculator() {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        clock.advance(10, TimeUnit.MINUTES)
    }

    private fun setupCategoryPageLayoutConfiguration() {
        settingsMutator.writeConfiguration(CATEGORY_PAGE_LAYOUT_CONFIGURATION) {
            segments {
                audience("Apparel retailers") {
                    criteria {
                        userType = RETAILER
                        isApparelRetailer = true
                    }
                    directValue { APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION }
                }
                audience("Core retailers") {
                    criteria {
                        userType = RETAILER
                        isApparelRetailer = false
                    }
                    directValue { CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION }
                }
                default {
                    directValue {
                        mapOf(
                            C1_DEFAULT to listOf(),
                            C2_DEFAULT to listOf(),
                            C3_DEFAULT to listOf(),
                        )
                    }
                }
            }
        }
    }

    // Reads the rendered SDUI carousel [Component] for the category page.
    private fun RetailerUserTester.getApparelNewProductsCarousel(pathIdentifier: String): Component? {
        return actionScopedRequestInformationProvider.asWebBrowser {
            this@getApparelNewProductsCarousel.inSession {
                layoutBrowseAndCategoryPageAction.browsePage(navigationPath = pathIdentifier, filterKeys = listOf())
            }
        }.getComponents().firstOrNull { it.loggingData?.componentName == APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME }
    }
}

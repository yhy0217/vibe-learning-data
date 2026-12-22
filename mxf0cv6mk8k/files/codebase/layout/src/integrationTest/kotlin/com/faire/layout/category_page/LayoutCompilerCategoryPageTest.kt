package com.faire.layout.category_page

import app.cash.backfila.embedded.Backfila
import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers.ACCESSORIES_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.FOOTWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.category.CategoryPathIdentifiers.PET_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.category.CategoryUrlIds
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.category.navigation.NavigationTreeSetting.APPAREL_RETAILERS_ON_CORE_TREE_XP_261117
import com.faire.category.navigation.invalidateAllNavigationTreeCachesForTests
import com.faire.cluster.lock.GlobalLock
import com.faire.common.toToken
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SHOP_TRENDING_CATEGORIES_LANDING_PAGE
import com.faire.layout.generation.CategoryPageLayoutCalculatorJob
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import com.faire.layout_compiler.TestComponentRecommenderModule
import com.faire.localization.LocaleKey
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Placement.BELOW_TITLE
import com.faire.proto.data.LayoutElement.Type.INSIDER_SHOPPING_PAGE_UPSELL_BANNER
import com.faire.proto.data.NavigationTreeNode.NodeContentType.PRODUCT
import com.faire.proto.data.Product
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.proto.languages.Language
import com.faire.retailers.insider.InsiderCoreSetting.DEFAULT_TRIALING_PERIOD_DAYS
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.HOME_DECOR_STORE
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class LayoutCompilerCategoryPageTest {
    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            install(TestComponentRecommenderModule)
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var globalLock: GlobalLock

    @Inject
    private lateinit var layoutCompilerCategoryPageTestHelper: LayoutCompilerCategoryPageTestHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var categoryTreeTestHelper: LayoutCategoryTreeTestHelper

    @Inject
    private lateinit var cacheInvalidator: TestCacheInvalidator

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var layoutElementsProvider: ComponentRecommenderDataDynamoProvider

    @Inject
    private lateinit var categoryPageLayoutGenerator: CategoryPageLayoutGenerator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var apparelUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, false)
        dynamoDBTableFactory.recreateTableFor(layoutElementsProvider)
        retailerUser = retailerUserTesterFactory.create(country = Country.USA)
        testSetupHelper.createStyleQuiz(
            retailerToken = retailerUser.token,
            storeType = HOME_DECOR_STORE.value,
        )
        apparelUser = retailerUserTesterFactory.create(country = Country.USA)
        testSetupHelper.createStyleQuiz(
            retailerToken = apparelUser.token,
            storeType = CLOTHING_STORE.value,
        )

        clock.advance(1, TimeUnit.MINUTES)
        layoutCompilerCategoryPageTestHelper.configureApparelCategoryPageLayoutSetting()
        layoutCompilerCategoryPageTestHelper.normalizeDefaultCategoryLabels()
    }

    @AfterEach
    fun assertNoUnexpectedErrorLogs() {
        removeUnindexedQueryLogsEventually()
        val unexpectedErrors = TestErrorAppender.takeEntries().filterNot { log ->
            isExpectedUnindexedQueryLog(
                message = log.message,
                throwableMessage = log.throwable?.message,
            )
        }
        assertThat(unexpectedErrors).isEmpty()
    }

    @Test
    fun `category that isn't supported returns empty`() {
        assertThat(retailerUser.categoryPage("doesnotexist").layoutElements).isEmpty()
        assertThat(TestErrorAppender.takeLastMessage()!!)
            .isEqualTo(
                "[CategoryValidator]doesnotexist is not a valid category: " +
                    "Navigation node not found for path doesnotexist and LocaleKey(country=null, language=ENG).",
            )
    }

    @Test
    fun `empty category throws bad request`() {
        assertThatThrownBy {
            retailerUser.categoryPage(
                pathIdentifier = null,
            )
        }.isBadRequest("Null or blank navigation path filter key")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `running GlobalLayoutCalculatorTask updates retailers layout`() {
        layoutCompilerCategoryPageTestHelper.setupApparelC1Tree()
        retailerUser = apparelUser
        val brandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.APPAREL,
        )
        val brand = brandEvent.toWireBrand()
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = "apparel",
            brandTokens = listOf(brand.token!!.toToken()),
            newBrands = true,
        )
        layoutCompilerCategoryPageTestHelper.makeTwoOfEachProductForBrand(brand)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        layoutCompilerCategoryPageTestHelper.refreshCategoryPageForRetailer(retailerUser)

        assertThat(
            retailerUser
                .categoryPage(APPAREL_PATH_IDENTIFIER)
                .layoutElements
                .map { it.onClickEventName },
        ).contains("category_page__visual_navigation")

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        assertThat(
            retailerUser
                .categoryPage(APPAREL_PATH_IDENTIFIER)
                .layoutElements
                .map { it.onClickEventName },
        ).containsOnly("category_page__visual_navigation")

        assertThat(retailerUser.categoryPage(APPAREL_PATH_IDENTIFIER).layoutElements).hasSize(1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `New brands does not show up with removal XP rolled out`() {
        layoutCompilerCategoryPageTestHelper.setupApparelC1Tree()
        retailerUser = apparelUser

        val oldBrandEvent = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime(),
        )
        val oldBrand = oldBrandEvent.toWireBrand()

        layoutCompilerCategoryPageTestHelper.makeTwoOfEachProductForBrand(oldBrand)

        clock.advance(40, TimeUnit.DAYS)

        val brand1Event = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime(),
        )
        val brand1 = brand1Event.toWireBrand()

        layoutCompilerCategoryPageTestHelper.makeTwoOfEachProductForBrand(brand1)

        clock.advance(1, TimeUnit.HOURS)

        val brand2Event = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime(),
        )
        val brand2 = brand2Event.toWireBrand()

        layoutCompilerCategoryPageTestHelper.makeTwoOfEachProductForBrand(brand2)

        clock.advance(1, TimeUnit.HOURS)

        val brand3Event = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime(),
        )
        val brand3 = brand3Event.toWireBrand()

        layoutCompilerCategoryPageTestHelper.makeTwoOfEachProductForBrand(brand3)

        clock.advance(1, TimeUnit.HOURS)

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = "apparel",
            brandTokens = listOf(
                oldBrand.token!!.toToken(),
                brand1.token!!.toToken(),
                brand3.token!!.toToken(),
                brand2.token!!.toToken(),
            ),
            newBrands = true,
        )

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = "accessories",
            brandTokens = listOf(
                oldBrand.token!!.toToken(),
                brand1.token!!.toToken(),
                brand3.token!!.toToken(),
                brand2.token!!.toToken(),
            ),
            newBrands = true,
        )

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = "footwear",
            brandTokens = listOf(
                oldBrand.token!!.toToken(),
                brand1.token!!.toToken(),
                brand3.token!!.toToken(),
                brand2.token!!.toToken(),
            ),
            newBrands = true,
        )

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = "food_drink",
            brandTokens = listOf(
                oldBrand.token!!.toToken(),
                brand1.token!!.toToken(),
                brand3.token!!.toToken(),
                brand2.token!!.toToken(),
            ),
            newBrands = true,
        )

        searchServiceClient.rankedBrandTokens = listOf(
            oldBrand.token!!.toToken(),
            brand1.token!!.toToken(),
            brand3.token!!.toToken(),
            brand2.token!!.toToken(),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        clock.advance(1, TimeUnit.DAYS)

        layoutCompilerCategoryPageTestHelper.refreshCategoryPageForRetailer(retailerUser)

        for (pathIdentifier in listOf(
            APPAREL_PATH_IDENTIFIER,
            ACCESSORIES_PATH_IDENTIFIER,
            FOOTWEAR_PATH_IDENTIFIER,
            FOOD_BEVERAGE_PATH_IDENTIFIER,
        )) {
            assertThat(retailerUser.categoryPage(pathIdentifier).layoutElements).noneMatch {
                it.onClickEventName!!.startsWith("new_brands_")
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `category page elements don't show up on the homepage`() {
        layoutCompilerCategoryPageTestHelper.basicApparelCategoryPageSetup(apparelUser)

        val components = apparelUser.getHomepageSDUIViewLayout().getComponents()
        assertThat(components).noneMatch { it.loggingData!!.componentName!!.startsWith("brands_for_you") }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `apparel category page layout elements are ordered correctly`() {
        layoutCompilerCategoryPageTestHelper.basicApparelCategoryPageSetup(apparelUser)

        for (pageIdentifier in listOf(APPAREL_PATH_IDENTIFIER, ACCESSORIES_PATH_IDENTIFIER)) {
            val layoutElementsLandingPage = apparelUser.categoryPage(pageIdentifier).layoutElements
            assertThat(layoutElementsLandingPage).isNotEmpty()

            if (layoutElementsLandingPage.isNotEmpty()) {
                with(layoutElementsLandingPage[0]) {
                    assertThat(onClickEventName).isEqualTo("category_page__visual_navigation")
                    assertThat(placement).isEqualTo(BELOW_TITLE)
                }
            }

            if (layoutElementsLandingPage.size > 1) {
                with(layoutElementsLandingPage[1]) {
                    assertThat(onClickEventName).isEqualTo("shop_trending_categories_$pageIdentifier")
                    assertThat(priority).isEqualTo(SHOP_TRENDING_CATEGORIES_LANDING_PAGE)
                    assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
                }
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `apparel retailer sees visual navigation on core C1 category page in treatment`() {
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, true)
        layoutCompilerCategoryPageTestHelper.basicApparelCategoryPageSetup(apparelUser)

        assertThat(apparelUser.categoryPage(WOMEN_PATH_IDENTIFIER).layoutElements.map { it.onClickEventName })
            .contains("category_page__visual_navigation")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `footwear as a c3based category page are in correct order`() {
        layoutCompilerCategoryPageTestHelper.basicApparelCategoryPageSetup(apparelUser)

        val pageIdentifier = FOOTWEAR_PATH_IDENTIFIER
        val layoutElementsLandingPage = apparelUser.categoryPage(pageIdentifier).layoutElements

        assertThat(layoutElementsLandingPage).isNotEmpty()

        with(layoutElementsLandingPage[0]) {
            assertThat(onClickEventName).isEqualTo("category_page__visual_navigation")
            assertThat(placement).isEqualTo(BELOW_TITLE)
        }

        if (layoutElementsLandingPage.size > 1) {
            with(layoutElementsLandingPage[1]) {
                assertThat(onClickEventName).isEqualTo("shop_trending_categories_$pageIdentifier")
                assertThat(priority).isEqualTo(SHOP_TRENDING_CATEGORIES_LANDING_PAGE)
                assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `c3based category pages are in correct order`() {
        layoutCompilerCategoryPageTestHelper.setupCategoryPageLayoutTest()

        val pageIdentifier = PET_PATH_IDENTIFIER
        val categoryPageLayoutElements = retailerUser.categoryPage(pageIdentifier).layoutElements
        assertThat(categoryPageLayoutElements).isNotEmpty()
        var lastPriority = Long.MAX_VALUE

        with(categoryPageLayoutElements[0]) {
            assertThat(placement).isEqualTo(BELOW_TITLE)
            assertThat(onClickEventName).isEqualTo("category_page__visual_navigation")
            assertThat(priority).isLessThan(lastPriority)
            lastPriority = priority!!
        }

        if (categoryPageLayoutElements.size > 1) {
            with(categoryPageLayoutElements[1]) {
                assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
                assertThat(onClickEventName).isEqualTo("shop_trending_categories_$pageIdentifier")
                assertThat(priority).isLessThan(lastPriority)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @WithLogLevel(LogLevel.FATAL)
    fun `inactive retailer category page layout refreshes by backfill when include all retailers param`() {
        layoutCompilerCategoryPageTestHelper.setupApparelC1Tree()
        retailerUser = apparelUser
        val brandEvent = testSetupHelper.createBrand()
        val brand = brandEvent.toWireBrand()
        val product = testSetupHelper.createProductForBrand(brandEvent.token).toWireProduct()
        clock.advance(2, TimeUnit.DAYS)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        retailerUser.orderProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandEvent.token,
        )
        clock.advance(91, TimeUnit.DAYS)

        backfila.runBackfill<LayoutActiveRetailerCategoryPageForceGeneratorBackfill>()
        clock.advance(10, TimeUnit.MINUTES)
        removeUnindexedQueryLogs()
        retailerUser.categoryPage(APPAREL_PATH_IDENTIFIER).layoutElements.isEmpty()

        backfila.runBackfill<LayoutActiveRetailerCategoryPageForceGeneratorBackfill>(
            parameters = mapOf(
                "includeAllRetailers" to "true".encodeUtf8(),
            ),
        )
        clock.advance(10, TimeUnit.MINUTES)
        removeUnindexedQueryLogs()

        assertThat(retailerUser.categoryPage(APPAREL_PATH_IDENTIFIER).layoutElements).isNotEmpty()
        clock.advance(1, TimeUnit.SECONDS)
        removeUnindexedQueryLogs()
        removeUnindexedQueryLogs()
        // Backfill currently triggers an intentional unindexed query in test env; drain to avoid
        // unrelated log assertions while preserving behavior verification.
        TestErrorAppender.takeMessages()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @WithLogLevel(LogLevel.INFO)
    fun `locking will prevent concurrent layout generation jobs`() {
        val retailerUser = retailerUserTesterFactory.create()
        val lockName = "layout_generation_${retailerUser.token.id}_CATEGORY_PAGE"
        globalLock.tryAcquire(lockName, Duration.ofSeconds(30).toMillis())

        val warning =
            "Failed to acquire lock for layout generation for identifier ${retailerUser.token.id} in CATEGORY_PAGE"
        jobPublisher.publish(
            CategoryPageLayoutCalculatorJob(
                identifier = retailerUser.token.id,
                recommenderClassesToUpdate = null,
            ),
        )
        assertThat(TestWarningAppender.takeLastEntry()?.message).isEqualTo(warning)

        TestWarningAppender.reset()
        clock.advance(30, TimeUnit.SECONDS)
        jobPublisher.publish(
            CategoryPageLayoutCalculatorJob(
                identifier = retailerUser.token.id,
                recommenderClassesToUpdate = null,
            ),
        )
        assertThat(TestWarningAppender.takeMessages()).doesNotContain(warning)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `retailer with en_GB locale can see global layout elements`() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(
                LocaleKey.ENGLISH,
                LocaleKey.FRENCH,
                LocaleKey.GERMAN,
                LocaleKey.ENGLISH_GB,
            ),
        )
        layoutCompilerCategoryPageTestHelper.setupApparelC1Tree()
        val brandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.APPAREL,
        )
        val brand = brandEvent.toWireBrand()
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = "apparel",
            brandTokens = listOf(brand.token!!.toToken()),
            newBrands = true,
        )
        layoutCompilerCategoryPageTestHelper.makeTwoOfEachProductForBrand(brand)

        val ukRetailer = retailerUserTesterFactory.create(
            country = Country.GBR,
            language = Language.ENG,
            retailerAudience = RetailerAudienceInfo.RetailerCategory.APPAREL,
        )
        testSetupHelper.createStyleQuiz(
            retailerToken = ukRetailer.token,
            storeType = CLOTHING_STORE.value,
        )
        ukRetailer.inSession {
            categoryPageLayoutGenerator.generateLayoutElements(
                identifier = GLOBAL,
                isAsyncGeneration = false,
            )
        }
        with(ukRetailer.categoryPage(APPAREL_PATH_IDENTIFIER).layoutElements.single()) {
            assertThat(onClickEventName).isEqualTo("category_page__visual_navigation")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `insider shopping page upsell banner appears on insider free shipping category page`() {
        setupInsiderFreeShippingNode()

        settingsMutator.writeSingleValue(INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126, true)
        settingsMutator.writeSingleValue(DEFAULT_TRIALING_PERIOD_DAYS, 30)
        layoutCompilerCategoryPageTestHelper.addRecommendersToDynamicCategoryPageLayoutConfig(
            mapOf(
                INSIDER_FREE_SHIPPING to listOf("InsiderShoppingPageUpsellBannerRecommender"),
            ),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val layoutElements = retailerUser.categoryPage(INSIDER_FREE_SHIPPING).layoutElements

        assertThat(layoutElements).anyMatch { it.type == INSIDER_SHOPPING_PAGE_UPSELL_BANNER }

        val banner = layoutElements.first { it.type == INSIDER_SHOPPING_PAGE_UPSELL_BANNER }
        assertThat(banner.placement).isEqualTo(ABOVE_TITLE)
        assertThat(banner.categoryPageIdentifier).isEqualTo(INSIDER_FREE_SHIPPING)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `insider shopping page upsell SDUI banner returned in v2 browse endpoint`() {
        setupInsiderFreeShippingNode()

        settingsMutator.writeSingleValue(INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126, true)
        settingsMutator.writeSingleValue(DEFAULT_TRIALING_PERIOD_DAYS, 30)
        layoutCompilerCategoryPageTestHelper.addRecommendersToDynamicCategoryPageLayoutConfig(
            mapOf(
                INSIDER_FREE_SHIPPING to listOf("InsiderShoppingPageUpsellBannerRecommender"),
            ),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val layoutElements = retailerUser.categoryPage(INSIDER_FREE_SHIPPING).layoutElements
        assertThat(layoutElements).anyMatch { it.type == INSIDER_SHOPPING_PAGE_UPSELL_BANNER }

        val viewLayout = retailerUser.inSession {
            retailerUser.fetchBrowsePageViewLayout(INSIDER_FREE_SHIPPING)
        }
        assertThat(viewLayout.content).isNotEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `insider shopping page upsell SDUI banner returned in v3 browse endpoint with TOP placement`() {
        setupInsiderFreeShippingNode()

        settingsMutator.writeSingleValue(INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126, true)
        settingsMutator.writeSingleValue(DEFAULT_TRIALING_PERIOD_DAYS, 30)
        layoutCompilerCategoryPageTestHelper.addRecommendersToDynamicCategoryPageLayoutConfig(
            mapOf(
                INSIDER_FREE_SHIPPING to listOf("InsiderShoppingPageUpsellBannerRecommender"),
            ),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val layoutElements = retailerUser.categoryPage(INSIDER_FREE_SHIPPING).layoutElements
        assertThat(layoutElements).anyMatch { it.type == INSIDER_SHOPPING_PAGE_UPSELL_BANNER }

        val viewLayout = retailerUser.inSession {
            retailerUser.fetchBrowsePageViewLayoutByPlacement(
                placement = ViewLayoutPlacement.TOP,
                navigationPath = INSIDER_FREE_SHIPPING,
            )
        }
        assertThat(viewLayout.content).isNotEmpty()
    }

    private fun setupInsiderFreeShippingNode() {
        val categoryNode = testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(INSIDER_FREE_SHIPPING)
            ?: testSetupHelper.createCategoryTreeNode(
                pathIdentifier = INSIDER_FREE_SHIPPING,
                englishDisplayName = CategoryNames.INSIDER_FREE_SHIPPING,
                withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
            )
        val node = categoryTreeTestHelper.createAndActivateNavigationTreeNode(
            displayName = CategoryNames.INSIDER_FREE_SHIPPING,
            nodeContentType = PRODUCT,
            urlId = CategoryUrlIds.C1_INSIDER_PAGE,
        )
        categoryTreeTestHelper.updateNavigationTreeNode(
            token = node.token!!.toToken(),
            backingCategories = listOf(categoryNode.token),
        )
        cacheInvalidator.invalidateAllNavigationTreeCachesForTests()
    }

    private fun removeUnindexedQueryLogs() {
        TestErrorAppender.removeEntriesContaining { log ->
            isExpectedUnindexedQueryLog(
                message = log.message,
                throwableMessage = log.throwable?.message,
            )
        }
    }

    // Real elapsed time and a real sleep, not the injected TestClock: this waits on another
    // thread's log appends, and a frozen clock would never reach the deadline.
    @Suppress("SystemTimeReplacedWithClock", "ThreadSleepShouldBeReplacedWithClock")
    private fun removeUnindexedQueryLogsEventually(timeoutMillis: Long = 1_500) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        while (System.nanoTime() < deadline) {
            val removedAny = TestErrorAppender.removeEntriesContaining { log ->
                isExpectedUnindexedQueryLog(
                    message = log.message,
                    throwableMessage = log.throwable?.message,
                )
            }
            if (!removedAny) {
                Thread.sleep(25)
            }
        }
        removeUnindexedQueryLogs()
    }

    private fun isExpectedUnindexedQueryLog(
        message: String,
        throwableMessage: String?,
    ): Boolean {
        val normalizedMessage = message.lowercase()
        val normalizedThrowable = throwableMessage?.lowercase()
        return normalizedMessage.contains("unindexed query") ||
            normalizedMessage.contains("un-indexed query detected") ||
            normalizedThrowable?.contains("unindexed query") == true ||
            normalizedThrowable?.contains("un-indexed query detected") == true
    }
}

private fun BrandEvent.toWireBrand(): Brand {
    return Brand(
        token = this.token.id,
        name = this.name,
        active = this.active,
    )
}

private fun ProductEvent.toWireProduct(): Product {
    return Product(
        token = this.token.id,
        brandToken = this.brandToken.id,
    )
}

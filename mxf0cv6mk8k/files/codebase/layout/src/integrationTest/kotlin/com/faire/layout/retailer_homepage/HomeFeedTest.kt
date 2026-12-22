package com.faire.layout.retailer_homepage

import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.category.navigation.invalidateAllNavigationTreeCachesForTests
import com.faire.common.mapToSet
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.OnClickEventNames.BRAND_REVIEW_REQUESTS
import com.faire.layout.OnClickEventNames.GROW_WITH_FAIRE_HOMEPAGE_BANNER
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.OnClickEventNames.MARKET_BANNER_HERO
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_END_DATE
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_SIGN_UP_END_DATE
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_START_DATE
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_ASYNC_251021
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Component
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Section
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.WebClientSize
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS

private val NO_FEED_ROWS_REQUIRED_FOR_INTERACTIVITY_BY_VIEWPORT = mapOf(
    WebClientSize.MOBILE.value to 0,
    WebClientSize.TABLET.value to 0,
    WebClientSize.DESKTOP.value to 0,
    WebClientSize.XLARGE_DESKTOP.value to 0,
)

private const val TARGET_SPEND_MINOR = 2_500_000L

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
@DisableInjectorCache
internal class HomeFeedTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var dynamoDBClient: FaireDynamoDBClient

    @Inject
    private lateinit var cacheInvalidator: TestCacheInvalidator

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testScenarioFactory: HomeFeedTestScenario.Factory

    private lateinit var scenario: HomeFeedTestScenario
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var retailerPreShowLaunchTime: DateTime
    private lateinit var eventStart: DateTime

    @BeforeEach
    fun setUp() {
        // Category/navigation trees are the recorded scenario; the feed fixtures (retailer, products,
        // order, market event, category images) are built afterwards as plain post-scenario writes.
        //
        // Every setting this class pins must be written *after* this call: the settings store is an
        // in-memory StatefulFake, so scenario replay restores it to the snapshot taken when the
        // scenario was first recorded, discarding anything written earlier in this method. Whether
        // this method records or replays depends on which class in the JVM reached
        // CategoriesTestScenario first, so writing settings before the call silently reverts them on
        // some runs and not others.
        testScenarioRunner.setup(categoriesTestScenarioFactory)

        settingsMutator.writeSingleValue(VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_ASYNC_251021, false)
        settingsMutator.writeSingleValue(VOLUME_PRICING_PROGRESS_TRACKING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(VOLUME_PRICING_DISABLED_ASYNC_251030, false)

        settingsMutator.writeSingleValue(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022, false)
        settingsMutator.writeSingleValue(MOBILE_BROWSE_TAB_REMOVAL_261008, false)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, true)

        scenario = testScenarioFactory.create()
        retailerUser = scenario.retailerUser

        // The scenario seeds the navigation tree and category images through the event-store fixture,
        // which (unlike the monolith's CategoryTestUtils) does not invalidate the navigation-tree
        // caches. These Redis-backed caches are shared across @DisableInjectorCache methods, so a stale
        // entry from an earlier method would otherwise be served, dropping the HOMEPAGE_SHORTCUTS
        // category tiles. Clear them so each method recomputes the navigation tree fresh.
        cacheInvalidator.invalidateAllNavigationTreeCachesForTests()

        // The DB fixtures for the feed carousels (clicked / C3 / PYML products, and the retailer's
        // cart) are created in the scenario factory so TestScenario records them once and replays them
        // per method. Here we only wire the in-memory fakes and data providers that reference those
        // products, which TestScenario cannot record or replay.
        wireProductClicks()
        wireRealTimePYML()
        wireCart()

        // Market set up
        retailerPreShowLaunchTime = scenario.retailerPreShowLaunchTime
        eventStart = scenario.eventStart
        clock.setNow(retailerPreShowLaunchTime.minusDays(2))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `feed content - full banner list with brand review`() {
        setUpBrandReviewBanner()
        setupGrowWithFaireBanner()

        val homepageComponents = getMobileHomeComponents()
        assertThat(homepageComponents.map { it.loggingData!!.componentName }).containsExactly(
            GROW_WITH_FAIRE_HOMEPAGE_BANNER,
            BRAND_REVIEW_REQUESTS,
            RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
        )
        val brandReviewComponent = homepageComponents.single {
            it.loggingData!!.componentName == BRAND_REVIEW_REQUESTS
        }
        assertThat(brandReviewComponent.brandReviewBannerComponent).isNotNull()
    }

    @Test
    fun `home feed first page response on web - shortcuts, recently viewed carousel and FPS`() {
        val homepageLayout = retailerUser.getHomepageSDUIViewLayout()
        val homepageComponents = homepageLayout.getComponents()
        assertThat(homepageComponents).hasSize(2)
        with(homepageComponents[0]) {
            assertThat(loggingData!!.componentName).isEqualTo(HOMEPAGE_SHORTCUTS)
            assertThat(carouselComponent).isNotNull()
            assertThat(loadingState).isEqualTo(Component.LoadingState.LOADED)
            assertThat(carouselComponent!!.tiles).hasSize(8)
        }
        with(homepageComponents[1]) {
            assertThat(loggingData!!.componentName).isEqualTo(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)
            assertThat(carouselComponent).isNotNull()
            assertThat(loadingState).isEqualTo(Component.LoadingState.LOADED)
            // The recently-viewed carousel always includes eligible carted-but-not-viewed products
            // (wireCart, needed for the COMPLETE_THE_CART shortcut) merged in with clicked ones
            // (wireProductClicks).
            assertThat(carouselComponent!!.tiles).hasSize(6)
        }

        verifyFPSContent(homepageLayout.content)
    }

    @Test
    fun `home feed first page response on the app - shortcuts hidden and FPS required for interactivity`() {
        val homepageLayout = getMobileHomeLayout()
        val homepageComponents = homepageLayout.getComponents()
        assertThat(homepageComponents).hasSize(1)
        with(homepageComponents.single()) {
            assertThat(loggingData!!.componentName).isEqualTo(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)
            assertThat(carouselComponent).isNotNull()
            assertThat(loadingState).isEqualTo(Component.LoadingState.LOADED)
            assertThat(carouselComponent!!.header_).isNotNull()
            assertThat(carouselComponent!!.tiles).hasSize(6)
        }

        verifyFPSContent(
            sections = homepageLayout.content,
            expectFeedRequiredForInteractivity = true,
            expectedRowsRequiredForInteractivityByViewport = mapOf(
                WebClientSize.MOBILE.value to 1,
                WebClientSize.TABLET.value to 1,
                WebClientSize.DESKTOP.value to 1,
                WebClientSize.XLARGE_DESKTOP.value to 1,
            ),
        )
    }

    @Test
    fun `Market homepage shows feed section during active market`() {
        clock.setNow(eventStart)

        val eventLayout = getMobileHomeLayout()
        verifyFPSContent(
            sections = eventLayout.content,
            expectedSectionCount = 3,
            expectedRowsRequiredForInteractivityByViewport = mapOf(),
        )
        assertThat(eventLayout.getComponents().mapToSet { it.loggingData!!.componentName }).containsExactly(
            MARKET_BANNER_HERO,
            RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
        )
    }

    @Test
    fun `Market and non-market homepage top sections have no phone or tablet padding on the app`() {
        val nonMarketTopPadding = getMobileHomeLayout()
            .content
            .single { it.filterablePaginatedSection == null }
            .style!!
            .responsiveHorizontalPadding

        clock.setNow(eventStart)
        val marketTopPaddings = getMobileHomeLayout()
            .content
            .filter { it.filterablePaginatedSection == null }
            .map { it.style!!.responsiveHorizontalPadding }

        assertThat(marketTopPaddings).hasSize(2).containsOnly(nonMarketTopPadding)
        with(nonMarketTopPadding!!) {
            assertThat(mobileAndAbove).isNull()
            assertThat(tabletAndAbove).isNull()
            assertThat(desktopAndAbove).isEqualTo(Spacing.XL)
        }
    }

    @Test
    fun `Market and non-market homepage feed use the same horizontal padding on web`() {
        clock.setNow(retailerPreShowLaunchTime.minusDays(2))
        val nonMarketFeedPadding = retailerUser.getHomepageSDUIViewLayout()
            .content
            .single { it.filterablePaginatedSection != null }
            .style!!
            .responsiveHorizontalPadding

        clock.setNow(eventStart)
        val marketFeedPadding = retailerUser.getHomepageSDUIViewLayout()
            .content
            .single { it.filterablePaginatedSection != null }
            .style!!
            .responsiveHorizontalPadding

        assertThat(marketFeedPadding).isEqualTo(nonMarketFeedPadding)
        with(marketFeedPadding!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.R)
            assertThat(tabletAndAbove).isEqualTo(Spacing.XXL)
            assertThat(desktopAndAbove).isEqualTo(Spacing.XXL)
        }
    }

    private fun setupGrowWithFaireBanner() {
        // Anchor the challenge/enrolment window to the current clock instead of a hardcoded calendar
        // date. The monolith left the clock at the natural test time and set the start date relative to
        // `now`; jumping the clock years away from the 2016-era fixtures would make the brand-review
        // order and the category shortcuts fall outside their own time windows and disappear.
        val now = clock.currentDateTime()
        settingsMutator.writeSingleValue(HOLIDAY_SPEND_CHALLENGE_START_DATE, now.minusDays(1))
        settingsMutator.writeSingleValue(HOLIDAY_SPEND_CHALLENGE_SIGN_UP_END_DATE, now.plusDays(30))
        settingsMutator.writeSingleValue(HOLIDAY_SPEND_CHALLENGE_END_DATE, now.plusDays(90))

        dynamoDBTableFactory.recreateTable(
            tableName = "gwf_holiday_spend_challenge_target",
            key = DynamoDBKeySchema(partitionKeyName = "retailer_token"),
        )
        dynamoDBClient.putItem(
            tableName = "gwf_holiday_spend_challenge_target",
            key = DynamoDBKey(partition = "retailer_token" to retailerUser.token.id),
            attributes = mapOf("spend_target_usd_minor" to TARGET_SPEND_MINOR.toString()),
        )
    }

    private fun setUpBrandReviewBanner() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime(),
        )

        clock.advance(9, DAYS)
    }

    private fun wireProductClicks() {
        streamingFeatureStoreServiceClient.setClickedProducts(
            scenario.clickedProducts.map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }

    private fun wireCart() {
        streamingFeatureStoreServiceClient.setCartedProducts(
            scenario.cartedProducts.map { product ->
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 50),
                )
            },
        )
    }

    private fun getMobileHomeComponents(): List<Component> {
        return actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getHomepageSDUIViewLayout().getComponents()
        }
    }

    private fun getMobileHomeLayout(): ViewLayout {
        return actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getHomepageSDUIViewLayout()
        }
    }

    private fun wireRealTimePYML() {
        searchServiceClient.addRecommendedRpcProducts(
            scenario.pymlProducts.map { product ->
                RpcProduct(
                    token = product.token.id,
                    productCandidateId = product.token.id,
                )
            },
        )
    }

    private fun verifyFPSContent(
        sections: List<Section>,
        expectedSectionCount: Int = 2,
        expectFeedRequiredForInteractivity: Boolean = false,
        expectedRowsRequiredForInteractivityByViewport: Map<Int, Int> = NO_FEED_ROWS_REQUIRED_FOR_INTERACTIVITY_BY_VIEWPORT,
    ) {
        // FPS-section *shape* (style, padding, FilterablePaginatedSection body fields) is asserted
        // by HomepageFeedSectionHelperTest. This helper only verifies the *composer-level* invariants:
        // the FPS is appended as the last section at the right position, and its dynamic fields
        // (isRequiredForInteractivity, numRowsRequiredForInteractivityByViewport) reflect the wiring
        // through HomepageFpsRowsCalculator.
        assertThat(sections).hasSize(expectedSectionCount)
        with(sections.last()) {
            assertThat(loggingData!!.sectionType).isEqualTo("FilterablePaginatedSection")
            assertThat(loggingData!!.sectionPosition).isEqualTo(expectedSectionCount)
            assertThat(isRequiredForInteractivity).isEqualTo(expectFeedRequiredForInteractivity)
            assertThat(filterablePaginatedSection!!.numRowsRequiredForInteractivityByViewport)
                .isEqualTo(expectedRowsRequiredForInteractivityByViewport)
        }
    }
}

package com.faire.layout.category_page

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum.RETAILER_PLACE_ORDER
import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.category.navigation.NavigationTreeSetting.FLASH_SALES_POWER_USER_250219
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_ENABLED
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_END_AT
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_START_AT
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.SeasonalHubSetting.SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.retailers.SaleC1FlashSalesCarouselEligibilityDataProvider
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class BrowseHubLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var categoryTreeTestHelper: LayoutCategoryTreeTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var browseHubLayoutTestUtil: BrowseHubLayoutTestUtil

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    private lateinit var retailer: RetailerUserTester
    private lateinit var recentlyViewedThemeProducts: List<Token<PRODUCT>>
    private lateinit var recommendedBrandTokens: List<Token<BRAND>>
    private lateinit var recommendedFlashSaleTokens: List<Token<FLASH_SALE>>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        retailer = retailerUserTesterFactory.create()
        categoryTreeTestHelper.setupBrowseHubNodes()

        settingsMutator.writeSingleValue(FLASH_SALES_POWER_USER_250219, true)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027, false)
        capabilitiesClient.addUserCapability(
            userToken = retailer.getBasicUser().token!!.toToken(),
            capability = RETAILER_PLACE_ORDER,
        )

        recentlyViewedThemeProducts = browseHubLayoutTestUtil.createRecentlyViewedProducts(
            retailer = retailer,
            hubTheme = "Any Theme",
        ).reversed()
        streamingFeatureStoreServiceClient.setClickedProducts(
            recentlyViewedThemeProducts.map { productToken ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = productToken.id),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
        recommendedBrandTokens = browseHubLayoutTestUtil.createRecommendedBrands(hubTheme = "Any Theme")
        recommendedFlashSaleTokens = browseHubLayoutTestUtil.createFlashSales()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `correct component placement`() {
        assertThat(
            browseHubLayoutTestUtil.getCategoryPageLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            ).map { it.recommenderClassName },
        ).containsExactly(
            // Recently viewed is served by BrowseRecentlyViewedSduiRecommenderV2, whose
            // convertToLegacyLayoutElementComponents branch keeps it on the legacy LayoutElement
            // path in the legacy recommender's slot.
            "BrowseFullWidthTitleBannerImageRecommender",
            "BrowseRecentlyViewedSduiRecommenderV2",
            "BrowseRecommendedBrandsSduiProducerRecommender",
            "BrowseFlashSalesRecommender",
        )
        assertThat(
            browseHubLayoutTestUtil.getCategoryPageLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
                isMobile = true,
            ).map { it.recommenderClassName },
        ).containsExactly(
            // Recently viewed is served by BrowseRecentlyViewedSduiRecommenderV2, whose
            // convertToLegacyLayoutElementComponents branch keeps it on the legacy LayoutElement
            // path in the legacy recommender's slot. The mobile grid header is served by
            // BrowseMobileSimpleTextBannerSduiProducerRecommender straight into the SDUI view layout, so
            // it has no legacy layout-element entry here.
            "BrowseFullWidthTitleBannerImageRecommender",
            "BrowseRecentlyViewedSduiRecommenderV2",
            "BrowseRecommendedBrandsSduiProducerRecommender",
            "BrowseFlashSalesRecommender",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `c2 has correct carousels placement`() {
        assertThat(
            browseHubLayoutTestUtil.getCategoryPageLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB_C2,
            ).map { it.recommenderClassName },
        ).containsExactly("BrowseFullWidthTitleBannerImageRecommender")

        assertThat(
            browseHubLayoutTestUtil.getCategoryPageLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB_C2,
                isMobile = true,
            ).map { it.recommenderClassName },
        ).containsExactly("BrowseFullWidthTitleBannerImageRecommender")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `title image banner`() {
        browseHubLayoutTestUtil.assertSDUIBrowseFullWidthTitleBanner(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedMainText = "The Mother’s Day Shop",
            expectedDescriptionText = "From indulgent self-care products to gardening essentials, " +
                "discover thoughtful gifts that your customers can’t wait to gift this Mother’s Day.",
            platform = WEB,
        )

        browseHubLayoutTestUtil.assertSDUIBrowseFullWidthTitleBanner(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedMainText = "The Mother’s Day Shop",
            expectedDescriptionText = "From indulgent self-care products to gardening essentials, " +
                "discover thoughtful gifts that your customers can’t wait to gift this Mother’s Day.",
            platform = APP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `valentines day shop title image banner without recommended brands carousel`() {
        listOf(false, true).forEach { isMobile ->
            val components = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.VALENTINES_DAY_SHOP,
                isMobile = isMobile,
            ).getComponents()

            assertThat(components).anyMatch { component ->
                component.loggingData?.componentType == LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER.name
            }
            assertThat(components).noneMatch { component ->
                component.loggingData?.componentName?.startsWith("browse_recommended_brands_recommender") == true
            }
        }

        val valentinesBanner = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.VALENTINES_DAY_SHOP,
        ).getComponents().mapNotNull { it.bannerComponent }
            .single { it.title?.text == "The Valentine’s Day Shop" }

        assertThat(valentinesBanner.description.single().text).isEqualTo(
            "From sweet treats to romantic keepsakes, " +
                "discover thoughtful gifts your customers can’t wait to give this Valentine’s Day.",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed carousel`() {
        browseHubLayoutTestUtil.assertBrowseRecentlyViewedCarousel(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedRecentlyViewedProducts = recentlyViewedThemeProducts,
            platform = WEB,
        )
        browseHubLayoutTestUtil.assertBrowseRecentlyViewedCarousel(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedRecentlyViewedProducts = recentlyViewedThemeProducts,
            platform = APP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `no recently viewed carousel for retailers in the seasonal hub product search treatment`() {
        settingsMutator.writeSingleValue(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027, true)

        listOf(false, true).forEach { isMobile ->
            val components = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
                isMobile = isMobile,
            ).getComponents()

            assertThat(components).isNotEmpty()
            assertThat(components).noneMatch { component ->
                component.loggingData?.componentName?.startsWith("browse_recently_viewed_recommender") == true
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommended brands carousel`() {
        browseHubLayoutTestUtil.assertBrowseRecommendedBrands(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedMainText = "Brands for Mother’s Day",
            expectedOnClickEventName = "browse_recommended_brands_recommender_browse_test_hub_web",
            recommendedBrandTokens = recommendedBrandTokens,
            platform = WEB,
        )
        browseHubLayoutTestUtil.assertBrowseRecommendedBrands(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedMainText = "Brands for Mother’s Day",
            expectedOnClickEventName = "browse_recommended_brands_recommender_browse_test_hub_app",
            recommendedBrandTokens = recommendedBrandTokens,
            platform = APP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommended flash sales carousel shows up when FLASH_SALES_POWER_USER_250219 is true`() {
        browseHubLayoutTestUtil.assertBrowseRecommendedFlashSalesSDUI(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            recommendedFlashSaleTokens = recommendedFlashSaleTokens,
            platform = WEB,
        )
        browseHubLayoutTestUtil.assertBrowseRecommendedFlashSalesSDUI(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            recommendedFlashSaleTokens = recommendedFlashSaleTokens,
            platform = APP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommended flash sales carousel shows up when FLASH_SALES_POWER_USER_250219 is false but user is in the eligible list`() {
        settingsMutator.writeSingleValue(FLASH_SALES_POWER_USER_250219, false)
        dataProviderTester.loadFromFileLines<SaleC1FlashSalesCarouselEligibilityDataProvider>(
            retailer.token.id,
        )

        browseHubLayoutTestUtil.assertBrowseRecommendedFlashSalesSDUI(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            recommendedFlashSaleTokens = recommendedFlashSaleTokens,
            platform = WEB,
        )
        browseHubLayoutTestUtil.assertBrowseRecommendedFlashSalesSDUI(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            recommendedFlashSaleTokens = recommendedFlashSaleTokens,
            platform = APP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommended flash sales carousel doesn't show up when FLASH_SALES_POWER_USER_250219 is false and user is not in the eligible list`() {
        settingsMutator.writeSingleValue(FLASH_SALES_POWER_USER_250219, false)
        assertThatNoComponentsMatchName("browse_flash_sales_recommender")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommended flash sales carousel doesn't show up when SEASONAL_WAREHOUSE_SALE_ENABLED is true`() {
        enableWarehouseSale()
        assertThatNoComponentsMatchName("browse_flash_sales_recommender")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `warehouse sale carousel`() {
        enableWarehouseSale()
        val warehouseFlashSaleTokens = browseHubLayoutTestUtil.createWarehouseSale()

        browseHubLayoutTestUtil.assertBrowseRecommendedWarehouseSalesSDUI(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            recommendedFlashSaleTokens = warehouseFlashSaleTokens,
            platform = WEB,
        )
        browseHubLayoutTestUtil.assertBrowseRecommendedWarehouseSalesSDUI(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            recommendedFlashSaleTokens = warehouseFlashSaleTokens,
            platform = APP,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `warehouse sale carousel doesn't show up when SEASONAL_WAREHOUSE_SALE_ENABLED is false`() {
        clock.setNow(settings.get(SEASONAL_WAREHOUSE_SALE_START_AT).toDateTime())
        browseHubLayoutTestUtil.createWarehouseSale()
        assertThatNoComponentsMatchName("browse_warehouse_sale_recommender")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `warehouse sale carousel doesn't show up when warehouse sale hasn't started yet`() {
        settingsMutator.writeSingleValue(SEASONAL_WAREHOUSE_SALE_ENABLED, true)
        clock.setNow(settings.get(SEASONAL_WAREHOUSE_SALE_START_AT).toDateTime().minusDays(1))
        browseHubLayoutTestUtil.createWarehouseSale()
        assertThatNoComponentsMatchName("browse_warehouse_sale_recommender")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `warehouse sale carousel doesn't show up when warehouse sale is over`() {
        settingsMutator.writeSingleValue(SEASONAL_WAREHOUSE_SALE_ENABLED, true)
        clock.setNow(settings.get(SEASONAL_WAREHOUSE_SALE_END_AT).toDateTime().plusDays(1))
        browseHubLayoutTestUtil.createWarehouseSale()
        assertThatNoComponentsMatchName("browse_warehouse_sale_recommender")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `no horizontal line divider`() {
        listOf(false, true).forEach { isMobile ->
            val components = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
                retailer = retailer,
                pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
                isMobile = isMobile,
            ).getComponents()

            assertThat(components).noneMatch { it.dividerComponent != null }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mobile simple text banner via SDUI recommender`() {
        browseHubLayoutTestUtil.assertSDUIBrowseMobileSimpleTextBanner(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            expectedMainText = "Find the perfect gift",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `FilterablePaginatedSection returned with SDUI migration`() {
        val webViewLayoutC1 = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
        )
        browseHubLayoutTestUtil.assertFilterablePaginatedSectionIsCorrect(
            viewLayout = webViewLayoutC1,
            navigationPath = CategoryNames.BROWSE_TEST_HUB,
            filterKeys = listOf(),
            isApp = false,
        )

        val webViewLayoutC2 = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB_C2,
        )
        browseHubLayoutTestUtil.assertFilterablePaginatedSectionIsCorrect(
            viewLayout = webViewLayoutC2,
            navigationPath = "${CategoryNames.BROWSE_TEST_HUB}|${CategoryNames.BROWSE_TEST_HUB_C2}",
            filterKeys = listOf(),
            isApp = false,
        )

        val mobileViewLayoutC1 = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            isMobile = true,
        )
        browseHubLayoutTestUtil.assertFilterablePaginatedSectionIsCorrect(
            viewLayout = mobileViewLayoutC1,
            navigationPath = CategoryNames.BROWSE_TEST_HUB,
            filterKeys = listOf(),
            isApp = true,
        )

        val mobileViewLayoutC2 = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB_C2,
            isMobile = true,
        )
        browseHubLayoutTestUtil.assertFilterablePaginatedSectionIsCorrect(
            viewLayout = mobileViewLayoutC2,
            navigationPath = "${CategoryNames.BROWSE_TEST_HUB}|${CategoryNames.BROWSE_TEST_HUB_C2}",
            filterKeys = listOf(),
            isApp = true,
        )
    }

    private fun assertThatNoComponentsMatchName(componentNamePrefix: String) {
        val webComponents = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            isMobile = false,
        ).getComponents()
        assertThat(webComponents).noneMatch { component ->
            component.loggingData!!.componentName ==
                "${componentNamePrefix}_${CategoryPathIdentifiers.BROWSE_TEST_HUB}_web"
        }

        val mobileComponents = browseHubLayoutTestUtil.getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = CategoryPathIdentifiers.BROWSE_TEST_HUB,
            isMobile = true,
        ).getComponents()
        assertThat(mobileComponents).noneMatch { component ->
            component.loggingData!!.componentName ==
                "${componentNamePrefix}_${CategoryPathIdentifiers.BROWSE_TEST_HUB}_mobile"
        }
    }

    private fun enableWarehouseSale() {
        clock.advance(32, TimeUnit.DAYS)
        settingsMutator.writeSingleValue(SEASONAL_WAREHOUSE_SALE_ENABLED, true)
        settingsMutator.writeSingleValue(SEASONAL_WAREHOUSE_SALE_START_AT, clock.currentTimeMillis())
        settingsMutator.writeSingleValue(SEASONAL_WAREHOUSE_SALE_END_AT, clock.currentTimeMillis() + TimeUnit.DAYS.toMillis(5))
    }
}

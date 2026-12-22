package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.category_page.CategoryPageLayoutFetcher
import com.faire.layout.getComponentsByName
import com.faire.layout.users.RetailerUserTester
import com.faire.promotional_events.PromotionalEventSetting.ACTIVE_MARKET_XP_OVERRIDE
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.ExperimentId
import com.faire.settings.SettingsMutator
import faire.promotional_events.PromotionalEvent
import faire.promotional_events.PromotionalEventOverride.MarketExperiencePreset
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.MARKETS)
internal class CategoryPageMarketAnnouncementBannerSduiProducerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var categoryPageLayoutFetcher: CategoryPageLayoutFetcher

    @Inject
    private lateinit var promotionalEventsService: PromotionalEventsService

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailer = retailerUserTesterFactory.create()
        testSetupHelper.createPromotionalEvent()
        settingsMutator.writeSingleValue(CATEGORY_PAGE_LAYOUT_CONFIGURATION, mapOf())
        settingsMutator.writeConfiguration(ACTIVE_MARKET_XP_OVERRIDE) {
            segments {
                testSegment(MarketExperiencePreset.SHOWTIME_DAY_2.name) {
                    directValue = MarketExperiencePreset.SHOWTIME_DAY_2
                }
                default { directValue = null }
            }
        }
        settingsMutator.override(
            identifier = ExperimentId.fromRetailerToken(retailer.token),
            setting = ACTIVE_MARKET_XP_OVERRIDE,
            overrideBucketName = MarketExperiencePreset.SHOWTIME_DAY_2.name,
        )
    }

    @Test
    fun `renders the Day N banner on the web All Brands page`() {
        val banners = fetchMarketAnnouncementBanners(pathIdentifier = ALL_BRANDS, isMobile = false)

        assertThat(banners).hasSize(1)
        val banner = banners.single()
        assertThat(banner.viewports).isEmpty()
        with(banner.marketAnnouncementBannerComponent!!) {
            assertThat(mobileTagline).isEqualTo("Welcome to Day 2")
            assertThat(tabletTagline).isEqualTo("Day 2")
            assertThat(buttonOnClick.single().navigate?.link).isEqualTo(marketListLink())
        }
    }

    @Test
    fun `renders nothing in the app`() {
        assertThat(fetchMarketAnnouncementBanners(pathIdentifier = ALL_BRANDS, isMobile = true)).isEmpty()
    }

    @Test
    fun `renders nothing on other category pages`() {
        assertThat(fetchMarketAnnouncementBanners(pathIdentifier = HOME_LIVING_PATH_IDENTIFIER, isMobile = false))
            .isEmpty()
    }

    private fun fetchMarketAnnouncementBanners(pathIdentifier: String, isMobile: Boolean): List<Component> {
        val fetch = {
            retailer.inSession {
                categoryPageLayoutFetcher.getSDUIPage(
                    CategoryPageLayoutRequest(
                        pathIdentifier = pathIdentifier,
                        pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
                    ),
                    ImpressionsRecorder.generateRequestId(),
                )
            }
        }
        val viewLayout = if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient { fetch() }
        } else {
            actionScopedRequestInformationProvider.asWebBrowser { fetch() }
        }
        return viewLayout.getComponentsByName(OnClickEventNames.CATEGORY_PAGE_MARKET_ANNOUNCEMENT_BANNER)
    }

    private fun featuredPromotionalEvent(): PromotionalEvent = retailer.inSession {
        promotionalEventsService.getFeaturedPromotionalEvent(
            TokenForPromotionalEvent.fromNullableRetailerToken(retailer.token),
        )!!.promotionalEvent!!
    }

    private fun marketListLink(): String = "/markets/${featuredPromotionalEvent().key}/all-specials/my-market-list"
}

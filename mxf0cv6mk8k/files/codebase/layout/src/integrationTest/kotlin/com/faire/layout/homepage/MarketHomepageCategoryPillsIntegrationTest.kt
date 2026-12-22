package com.faire.layout.homepage

import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.OnClickEventNames.MARKET_BANNER_HERO
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.homepage.mobile_specific_recommenders.SDUIHomeCategoryPillsComponentFactory
import com.faire.layout.users.RetailerUserTester
import com.faire.promotional_events.PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2024
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.HomeCategoryPillsComponent
import com.faire.proto.data.Image
import com.faire.proto.data.Spacing
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
@MiskTest(startService = true)
internal class MarketHomepageCategoryPillsIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerToken = retailerUser.token,
        )
        val now = clock.currentDateTime()
        val activeEvent = testSetupHelper.createPromotionalEvent(
            overrideLegacyEventType = FAIRE_MARKET_JULY_2024,
            startAt = now.minusHours(1),
            endAt = now.plusDays(2),
        )
        val activeEventWithStyle = activeEvent.copy(
            event = activeEvent.event?.copy(
                mainStyle = CurrentPromotionalEventResponse.PromotionalEvent.Style(
                    layoutElementColors = ConfigurableLayoutElementColors(
                        mainTextColor = "#FFFFFF",
                        descriptionTextColor = "#FFFFFF",
                        backgroundColor = "#56160C",
                    ),
                ),
                images = CurrentPromotionalEventResponse.PromotionalEvent.Images(
                    desktopHomepageLogoImage = Image(url = "https://cdn.faire.com/hero-logo.png"),
                    webHomepageFooterIconImage = Image(url = "https://cdn.faire.com/hero-footer.png"),
                ),
            ),
        )
        settingsMutator.writeSingleValue(
            setting = ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
            value = listOf(activeEventWithStyle),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `iOS sessions in the Browse tab removal treatment get the category pills right above the market hero, on its background`() {
        val headerSection = actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS) {
            retailerUser.getHomepageSDUIViewLayout()
        }.content.mapNotNull { it.layoutSection }.first { section ->
            section.components.any { it.homeCategoryPillsComponent != null }
        }

        assertThat(headerSection.components.map { it.loggingData?.componentName })
            .containsExactly(SDUIHomeCategoryPillsComponentFactory.COMPONENT_NAME, MARKET_BANNER_HERO)
        assertThat(headerSection.layout!!.stackLayout!!.rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        val pills = headerSection.components[0]
        val hero = headerSection.components[1]
        assertThat(pills.style!!.backgroundServerColor).isNotNull().isEqualTo(hero.style!!.backgroundServerColor)
        assertThat(pills.homeCategoryPillsComponent!!.variant)
            .isEqualTo(HomeCategoryPillsComponent.Variant.MARKET)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `iOS sessions in the Browse tab removal control do not get the category pills on the market home`() {
        settingsMutator.writeSingleValue(MOBILE_BROWSE_TAB_REMOVAL_261008, false)

        val components = actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS) {
            retailerUser.getHomepageSDUIViewLayout()
        }.getComponents()

        assertThat(components.mapNotNull { it.loggingData?.componentName }).contains(MARKET_BANNER_HERO)
        assertThat(components.mapNotNull { it.homeCategoryPillsComponent }).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `web sessions do not get the category pills on the market home`() {
        val components = actionScopedRequestInformationProvider.asWebBrowser {
            retailerUser.getHomepageSDUIViewLayout()
        }.getComponents()

        assertThat(components.mapNotNull { it.homeCategoryPillsComponent }).isEmpty()
    }
}

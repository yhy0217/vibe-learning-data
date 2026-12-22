package com.faire.layout.homepage

import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.LayoutServiceSetting.MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624
import com.faire.layout.OnClickEventNames
import com.faire.layout.RecommenderMigrationParityTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.promotional_events.PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2024
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.Image
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val HERO_LOGO_IMAGE_URL = "https://cdn.faire.com/hero-logo.png"
private const val HERO_FOOTER_IMAGE_URL = "https://cdn.faire.com/hero-footer.png"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class MarketHeroBannerHomepageMigrationParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var parityTestUtils: RecommenderMigrationParityTestUtils

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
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
                        backgroundColor = "#111111",
                    ),
                ),
                images = CurrentPromotionalEventResponse.PromotionalEvent.Images(
                    desktopHomepageLogoImage = Image(url = HERO_LOGO_IMAGE_URL),
                    webHomepageFooterIconImage = Image(url = HERO_FOOTER_IMAGE_URL),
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
    fun `legacy and modernized recommenders render an equivalent market hero banner`() {
        parityTestUtils.assertBannerFamilyMigrationParity(
            migrationSetting = MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624,
            componentNames = listOf(OnClickEventNames.MARKET_BANNER_HERO),
            regenerateAndFetchPage = {
                taskRunner.runTask<GlobalLayoutCalculatorTask>()
                retailerUser.getHomepageSDUIViewLayout()
            },
        )
    }
}

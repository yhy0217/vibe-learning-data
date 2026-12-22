package com.faire.layout.homepage

import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutServiceSetting.MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627
import com.faire.layout.OnClickEventNames
import com.faire.layout.RecommenderMigrationParityTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandOrder
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.SECONDS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class BrandReviewMobileHomepageBannerMigrationParityTest {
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

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var parityTestUtils: RecommenderMigrationParityTestUtils

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf("X-IF-APP-OS" to "iOS"),
            resetRequestInformation = false,
        ) {}

        retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createProductForBrand(brand.token)
        testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime(),
        )

        clock.advance(7, DAYS)
        clock.advance(1, DAYS)
        clock.advance(1, SECONDS)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `legacy and modernized recommenders are mutually exclusive and render equivalent banners`() {
        settingsMutator.writeSingleValue(MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627, false)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        val legacyLayout = retailerUser.getHomepageSDUIViewLayout()
        assertThat(legacyLayout.getComponentsByName(OnClickEventNames.BRAND_REVIEW_REQUESTS)).hasSize(1)

        settingsMutator.writeSingleValue(MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627, true)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        val modernLayout = retailerUser.getHomepageSDUIViewLayout()
        assertThat(modernLayout.getComponentsByName(OnClickEventNames.BRAND_REVIEW_REQUESTS)).hasSize(1)

        parityTestUtils.assertBannerFamilyMigrationParity(
            migrationSetting = MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627,
            componentNames = listOf(OnClickEventNames.BRAND_REVIEW_REQUESTS),
            regenerateAndFetchPage = {
                taskRunner.runTask<GlobalLayoutCalculatorTask>()
                retailerUser.getHomepageSDUIViewLayout()
            },
        )
    }
}

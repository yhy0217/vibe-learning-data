package com.faire.product_purchasability

import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_OOS_TO_PREORDER_BANNER_DISMISSED
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.users.BrandMilestoneQueries
import com.faire.users.DbBrandMilestone
import com.faire.users.UserMilestonesService
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@MiskTest(startService = true)
internal class RecentlyOosOptionsBannerResetJobHandlerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .withEntities(DbBrandMilestone::class)
        .withClassUnderTest(RecentlyOosOptionsBannerResetJobHandler::class)
        .buildMiskTestModule(RecentlyOosOptionsBannerResetJobHandlerTest::class)

    @Inject
    private lateinit var handler: RecentlyOosOptionsBannerResetJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var milestonesService: UserMilestonesService

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = brandDbSeeder.seed()
        dismissBanner(brandToken)
    }

    @Test
    fun `resets the dismissed milestone for the job's brand`() {
        val result = handler.handle(RecentlyOosOptionsBannerResetJob(brandToken = brandToken))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(milestoneCount(brandToken)).isEqualTo(0)
    }

    @Test
    fun `does not reset the milestone for a different brand`() {
        val otherBrandToken = brandDbSeeder.seed()
        dismissBanner(otherBrandToken)

        handler.handle(RecentlyOosOptionsBannerResetJob(brandToken = brandToken))

        assertThat(milestoneCount(brandToken)).isEqualTo(0)
        assertThat(milestoneCount(otherBrandToken)).isEqualTo(1)
    }

    @Test
    fun `no-ops when the brand has no dismissed milestone`() {
        val brandWithoutMilestone = brandDbSeeder.seed()

        val result = handler.handle(RecentlyOosOptionsBannerResetJob(brandToken = brandWithoutMilestone))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(milestoneCount(brandWithoutMilestone)).isEqualTo(0)
    }

    private fun dismissBanner(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            milestonesService.setBrandMilestone(
                session = session,
                brandToken = brandToken,
                milestone = BRAND_OOS_TO_PREORDER_BANNER_DISMISSED,
            )
        }
    }

    private fun milestoneCount(brandToken: Token<BRAND>): Long {
        return transactor.callPrimaryReadOnly { session ->
            BrandMilestoneQueries.getBrandMilestoneByBrandAndType(
                session = session,
                brandToken = brandToken,
                brandMilestone = BRAND_OOS_TO_PREORDER_BANNER_DISMISSED,
            )?.count ?: 0
        }
    }
}

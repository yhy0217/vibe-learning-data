package com.faire.product_purchasability

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.UserMilestone
import com.faire.users.UserMilestonesService
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resets the BRAND_OOS_TO_PREORDER_BANNER_DISMISSED milestone when a product option becomes
 * unpurchasable (SALES_PAUSED). This allows the OOS to Preorder banner to be shown again to
 * the brand after they've dismissed it and the product subsequently goes out of stock.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RecentlyOosOptionsBannerResetJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val milestonesService: UserMilestonesService,
) : JobHandler<RecentlyOosOptionsBannerResetJob> {
    override fun handle(job: RecentlyOosOptionsBannerResetJob): JobRun {
        return transactor.callPrimary { session ->
            milestonesService.resetBrandMilestoneCount(
                session = session,
                brandToken = job.brandToken,
                milestone = UserMilestone.BrandMilestone.BRAND_OOS_TO_PREORDER_BANNER_DISMISSED,
            )
            JobRun.done()
        }
    }
}

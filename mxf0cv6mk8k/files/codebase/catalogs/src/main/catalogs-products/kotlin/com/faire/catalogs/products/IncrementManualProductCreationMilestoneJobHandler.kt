package com.faire.catalogs.products

import com.faire.catalogs.products.jobs.IncrementManualProductCreationMilestoneJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrow
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.SetUserMilestoneRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class IncrementManualProductCreationMilestoneJobHandler @Inject constructor(
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi,
) : JobHandler<IncrementManualProductCreationMilestoneJob> {
    override fun handle(job: IncrementManualProductCreationMilestoneJob): JobRun {
        internalMilestoneServiceApi.setMilestone(
            SetUserMilestoneRequest(
                userToken = job.userToken.id,
                userMilestone = UserMilestone(
                    brandMilestone = BrandMilestone.MANUAL_PRODUCT_CREATED_VIA_SPE,
                ),
                brandToken = job.brandToken.id,
            ),
        ).safeExecuteOrThrow {
            RuntimeException(
                "Failed to set MANUAL_PRODUCT_CREATED_VIA_SPE milestone for user ${job.userToken}",
            )
        }
        return JobRun.done()
    }
}

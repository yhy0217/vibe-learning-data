package com.faire.carts.issues.auto_resolution

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class MarkStaleCartItemResolutionAsDeletableJobHandler @Inject constructor(
    private val autoResolutionRecordManager: AutoResolutionRecordManager,
) : JobHandler<MarkStaleCartItemResolutionAsDeletableJob> {
    override fun handle(job: MarkStaleCartItemResolutionAsDeletableJob): JobRun {
        autoResolutionRecordManager.markResolutionRecordForCartItemAndReasonAsReadyForDeletion(
            cartItemToken = job.cartItemToken,
            reason = job.reason,
        )
        return JobRun.done()
    }
}

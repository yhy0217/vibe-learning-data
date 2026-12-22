package com.faire.carts.issues.auto_resolution

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class MarkAutoResolutionAsDeletableJobHandler @Inject constructor(
    private val autoResolutionRecordManager: AutoResolutionRecordManager,
) : JobHandler<MarkAutoResolutionAsDeletableJob> {
    override fun handle(job: MarkAutoResolutionAsDeletableJob): JobRun {
        autoResolutionRecordManager.markResolutionRecordsForItemAsReadyForDeletion(job.cartItemToken)
        return JobRun.done()
    }
}

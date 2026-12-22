package com.faire.shipments.jobs.ups

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.ups.UpsLeadTnSftpOutputService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class QueueUpsCustomSolutionInputShipmentsJobHandler @Inject constructor(
    private val upsLeadTnSftpOutputService: UpsLeadTnSftpOutputService,
) : JobHandler<QueueUpsCustomSolutionInputShipmentsJob> {
    override fun handle(job: QueueUpsCustomSolutionInputShipmentsJob): JobRun {
        upsLeadTnSftpOutputService.queueCustomSolutionInputShipments(job)
        return JobRun.done()
    }
}

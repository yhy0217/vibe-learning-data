package com.faire.shipments.jobs.ups

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.ups.UpsLeadTnSftpService
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class UpsUploadLeadTrackingNumSftpCsvJob : MqJob

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class UpsUploadLeadTrackingNumSftpCsvJobHandler @Inject constructor(
    private val upsLeadTnSftpService: UpsLeadTnSftpService,
) : JobHandler<UpsUploadLeadTrackingNumSftpCsvJob> {
    override fun handle(job: UpsUploadLeadTrackingNumSftpCsvJob): JobRun {
        upsLeadTnSftpService.sendLeadTnInputFile()
        return JobRun.done()
    }
}

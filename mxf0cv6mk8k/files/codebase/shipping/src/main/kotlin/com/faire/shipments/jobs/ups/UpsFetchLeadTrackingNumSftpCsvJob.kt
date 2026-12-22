package com.faire.shipments.jobs.ups

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.vendor.ups.UpsLeadTnSftpOutputService
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class UpsFetchLeadTrackingNumSftpCsvJob : MqJob

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class UpsFetchLeadTrackingNumSftpCsvJobHandler @Inject constructor(
    private val upsLeadTnSftpOutputService: UpsLeadTnSftpOutputService,
    private val clock: Clock,
) : JobHandler<UpsFetchLeadTrackingNumSftpCsvJob> {
    override fun handle(job: UpsFetchLeadTrackingNumSftpCsvJob): JobRun {
        val now = clock.currentDateTime()
        val pendingFiles = upsLeadTnSftpOutputService.listPendingFiles()

        val processedFiles = pendingFiles.takeWhile { fileName ->
            upsLeadTnSftpOutputService.processFile(fileName, now)
        }

        val lastFile = processedFiles.lastOrNull()
        if (lastFile != null) upsLeadTnSftpOutputService.setLastProcessedFile(lastFile)

        return if (processedFiles.size == pendingFiles.size) JobRun.done() else JobRun.retry()
    }
}

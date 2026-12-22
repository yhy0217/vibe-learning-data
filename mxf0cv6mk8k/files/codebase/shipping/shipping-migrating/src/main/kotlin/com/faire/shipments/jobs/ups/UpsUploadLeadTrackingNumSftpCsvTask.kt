package com.faire.shipments.jobs.ups

import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class UpsUploadLeadTrackingNumSftpCsvTask @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val env: Env,
) : Task {
    override fun doWork() {
        if (env.name == Env.PRODUCTION || env.isTest) {
            jobPublisher.publish(UpsUploadLeadTrackingNumSftpCsvJob())
        }
    }
}

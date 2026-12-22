package com.faire.shipping.guaranteed_dtf.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK
import com.faire.shipping.guaranteed_dtf.jobs.UpfrontDtfBrandEligibilityIngestJob
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.DUTIES)

/** Weekly task that enqueues ingestion of the brand eligibility CSV from S3 into brand shipping preferences. */
@Singleton
@TagProductArea(ProductArea.DUTIES)
class GuaranteedDtfBrandEligibilityTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : Task {
    override fun doWork() {
        if (!settings.get(ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK)) {
            logger.warn("Guaranteed DTF Brand Eligibility Task is disabled. Skipping execution.")
            return
        }

        jobPublisher.publish(UpfrontDtfBrandEligibilityIngestJob())
    }
}

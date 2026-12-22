package com.faire.shipping.pallet_shipping.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK
import com.faire.shipping.pallet_brand_eligibility.ingest.PalletShippingBrandEligibilityIngestJob
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Weekly task that enqueues ingestion of the DS pallet brand eligibility CSV into `dag_eligible`. */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
class PalletShippingBrandEligibilityTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : Task {
    override fun doWork() {
        if (!settings.get(ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK)) {
            return
        }

        jobPublisher.publish(PalletShippingBrandEligibilityIngestJob())
    }
}

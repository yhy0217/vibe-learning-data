package com.faire.shipping.fulfillment.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBrandCaseMeasurementsJob
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver.Companion.CASE_MEASUREMENTS_SYNC_CONFIG_TYPES
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncCaseMeasurementsTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val shipbobSyncSettingsResolver: ShipbobSyncSettingsResolver,
) : Task {

    override fun doWork() {
        val brandTokensWithSyncEnabled =
            shipbobSyncSettingsResolver.brandsWithValidAuthAndSyncEnabled(CASE_MEASUREMENTS_SYNC_CONFIG_TYPES)
        if (brandTokensWithSyncEnabled.isEmpty()) {
            return
        }

        val jobs = brandTokensWithSyncEnabled.map { brandToken ->
            FulfillmentSyncBrandCaseMeasurementsJob(
                brandToken = brandToken,
            )
        }

        jobPublisher.publishInBatch(jobs)

        logger.info(
            message = "Published case measurements sync jobs for FBF brands",
            metadata = CustomLogDetails.metadata("totalBrands" to jobs.size),
        )
    }
}

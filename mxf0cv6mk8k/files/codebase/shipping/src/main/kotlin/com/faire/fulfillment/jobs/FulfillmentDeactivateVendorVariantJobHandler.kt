package com.faire.fulfillment.jobs

import com.faire.cluster.lock.GlobalLock
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fulfillment.jobs.FulfillmentCreateOrUpdateProductJobHandler.Companion.PRODUCT_SYNC_LOCK_DURATION
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentDeactivateVendorVariantJobHandler @Inject constructor(
    private val globalLock: GlobalLock,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
) : JobHandler<FulfillmentDeactivateVendorVariantJob> {
    override fun handle(job: FulfillmentDeactivateVendorVariantJob): JobRun {
        val isProductSyncEnabled = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = job.brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (!isProductSyncEnabled) {
            return JobRun.skip("PRODUCT_SYNC not enabled for brand ${job.brandToken.id}")
        }

        val lockResult = globalLock.tryRunWithLock(
            lockName = FulfillmentCreateOrUpdateProductJobHandler.productSyncLockName(job.productToken),
            lockDurationMillis = PRODUCT_SYNC_LOCK_DURATION.toMillis(),
        ) {
            try {
                fulfillmentVendorClient.deactivateVendorVariant(
                    brandToken = job.brandToken,
                    productToken = job.productToken,
                    productOptionToken = job.productOptionToken,
                    optionName = job.optionName,
                    brandCode = job.brandCode,
                )
            } catch (e: FulfillmentVendorClientException.VariantHasInventory) {
                logger.warn(
                    message = "ShipBob rejected variant deactivation due to inventory - not retrying",
                    throwable = e,
                    metadata = mapOf(
                        "brandToken" to job.brandToken.id,
                        "productToken" to job.productToken.id,
                        "productOptionToken" to job.productOptionToken.id,
                        "shipbobError" to e.message,
                    ),
                )
            }
        }

        return when (lockResult) {
            is GlobalLock.RunResult.Executed -> JobRun.done()
            is GlobalLock.RunResult.CouldNotLock -> JobRun.tryLater(
                message = "Product sync lock is currently held for ${job.productToken}",
                duration = Duration.ofSeconds(2),
            )
        }
    }
}

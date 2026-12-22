package com.faire.fulfillment.jobs

import com.faire.cluster.lock.GlobalLock
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCreateOrUpdateProductJobHandler @Inject constructor(
    private val globalLock: GlobalLock,
    private val fulfillmentProductUpdateService: FulfillmentProductService,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val randoms: Randoms,
) : JobHandler<FulfillmentCreateOrUpdateProductJob> {
    override fun handle(job: FulfillmentCreateOrUpdateProductJob): JobRun {
        val isProductSyncEnabled = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = job.brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )
        if (!isProductSyncEnabled) {
            logger.info(
                "Skipping product create/update - PRODUCT_SYNC not enabled",
                mapOf("brandToken" to job.brandToken.id),
            )
            return JobRun.skip("PRODUCT_SYNC not enabled for brand ${job.brandToken.id}")
        }

        val lockResult = try {
            globalLock.tryRunWithLock(
                lockName = productSyncLockName(job.productToken),
                lockDurationMillis = PRODUCT_SYNC_LOCK_DURATION.toMillis(),
            ) {
                fulfillmentProductUpdateService.handleProductUpdates(
                    brandToken = job.brandToken,
                    productToken = job.productToken,
                    productDetails = job.productDetails,
                    productOptionDetails = job.productOptionDetails,
                    fulfillmentPreferences = job.fulfillmentPreferences.orEmpty(),
                )
            }
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        } catch (e: FulfillmentVendorClientException.DuplicateVariantNames) {
            return JobRun.abort(
                "ShipBob rejected duplicate variant names for product ${job.productToken.id} of brand ${job.brandToken.id}",
                e,
            )
        }

        return when (lockResult) {
            is GlobalLock.RunResult.Executed -> JobRun.done()
            is GlobalLock.RunResult.CouldNotLock -> JobRun.tryLater(
                message = "Product sync lock is currently held for ${job.productToken}",
                duration = Duration.ofSeconds(2),
            )
        }
    }

    companion object {
        internal val PRODUCT_SYNC_LOCK_DURATION: Duration = Duration.ofSeconds(10)

        internal fun productSyncLockName(productToken: Token<PRODUCT>): String =
            "fulfillment-product-sync-${productToken.id}"
    }
}

package com.faire.fulfillment.staging_simulation

import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fulfillment.jobs.FulfillmentCreateOrUpdateProductJobHandler
import com.faire.fulfillment.jobs.FulfillmentDeactivateVendorVariantJobHandler
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val LOCK_NAME_PREFIX = "fulfillment-simulated-match-brand"
private const val LOCK_DURATION_MILLIS = 5 * 60 * 1000L

@OperationalDoc(
    purpose = "Creates or updates ShipBob products from staging unless the product has simulated vendor matches.",
    failureImpact = "Product data on ShipBob may be stale for products synced from staging.",
)
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class StagingFulfillmentCreateOrUpdateProductJobHandler @Inject constructor(
    private val delegate: FulfillmentCreateOrUpdateProductJobHandler,
    private val matchGuard: StagingFulfillmentProductMatchGuard,
) : JobHandler<FulfillmentCreateOrUpdateProductJob> by delegate {
    override fun handle(job: FulfillmentCreateOrUpdateProductJob): JobRun =
        matchGuard.runUnlessSimulated(job.brandToken, job.productToken) { delegate.handle(job) }
}

@OperationalDoc(
    purpose = "Deactivates ShipBob variants from staging unless the product or variant ID is simulated.",
    failureImpact = "Variants deactivated on staging may remain active on ShipBob.",
)
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class StagingFulfillmentDeactivateVendorVariantJobHandler @Inject constructor(
    private val delegate: FulfillmentDeactivateVendorVariantJobHandler,
    private val matchGuard: StagingFulfillmentProductMatchGuard,
) : JobHandler<FulfillmentDeactivateVendorVariantJob> by delegate {
    override fun handle(job: FulfillmentDeactivateVendorVariantJob): JobRun =
        matchGuard.runUnlessSimulated(job.brandToken, job.productToken, job.productOptionToken) { delegate.handle(job) }
}

/** Keeps the simulator from inserting matches between a staging job's guard check and its ShipBob call. */
@Singleton
internal class StagingFulfillmentProductMatchGuard @Inject constructor(
    private val globalLock: GlobalLock,
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun runUnlessSimulated(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>? = null,
        run: () -> JobRun,
    ): JobRun {
        return tryWithBrandLock(brandToken) {
            if (hasSimulatedMatch(productToken, optionToken)) {
                JobRun.skip("Product ${productToken.id} has a simulated ShipBob vendor match")
            } else {
                run()
            }
        } ?: JobRun.tryLater(
            message = "Simulated vendor match lock is held for brand ${brandToken.id}",
            duration = Duration.ofSeconds(2),
        )
    }

    fun <T : Any> tryWithBrandLock(brandToken: Token<BRAND>, block: () -> T): T? {
        return when (
            val result = globalLock.tryRunWithLock(
                lockName = "$LOCK_NAME_PREFIX-${brandToken.id}",
                lockDurationMillis = LOCK_DURATION_MILLIS,
                runnable = block,
            )
        ) {
            is GlobalLock.RunResult.Executed -> result.result
            is GlobalLock.RunResult.CouldNotLock -> null
        }
    }

    private fun hasSimulatedMatch(productToken: Token<PRODUCT>, optionToken: Token<PRODUCT_OPTION>?): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken),
            ).any { match ->
                val matchOption = match.productOptionToken
                val relevant = optionToken == null || matchOption == null || matchOption == optionToken
                relevant && SimulatedFulfillmentVendorIds.isSimulated(match.vendorProductId, match.vendorInventoryId)
            }
        }
    }
}

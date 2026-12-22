// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.product.ProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class LogProductPurchasabilityJobHandler @Inject internal constructor(
    private val logProductPurchasabilityEventWriter: LogProductPurchasabilityKinesisWriter,
    private val transactor: Transactor,
    private val clock: Clock,
) : JobHandler<LogProductPurchasabilityJob> {

    override fun handle(job: LogProductPurchasabilityJob): JobRun {
        // TODO: switch to read from replica and handle replication delay by retrying after some time.
        val log = transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, job.productToken)
            if (dbProduct.version != job.enqueuedVersion) {
                throw JobHandler.SkipJobException("product has updated since job enqueued. Wait for the next job.")
            }
            LogProductPurchasabilityKinesisWriter.ProductPurchasabilityLog(
                productToken = dbProduct.token.id,
                version = dbProduct.version,
                isPurchasable = dbProduct.isPurchasable(),
                createdAt = clock.currentInstant(),
            )
        }
        logProductPurchasabilityEventWriter.logToKinesis(log)
        return JobRun.done()
    }
}

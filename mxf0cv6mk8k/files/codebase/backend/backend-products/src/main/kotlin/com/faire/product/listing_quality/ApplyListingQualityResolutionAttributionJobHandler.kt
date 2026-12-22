// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.listing_quality

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductLastUpdateSourceQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/** Attribute resolved issue to a last update sources */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class ApplyListingQualityResolutionAttributionJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<ApplyListingQualityResolutionAttributionJob> {
    override fun handle(job: ApplyListingQualityResolutionAttributionJob): JobRun {
        val result = transactor.callPrimary { session ->
            val dbIssue = ProductListingQualityIssueQueries.findById(session, job.issueId)
            val productToken = dbIssue.productListingQualityMetrics.productToken

            val dbProductLastUpdateSource = ProductLastUpdateSourceQueries.findLastUpdateSourceForProduct(
                session = session,
                productToken = productToken,
            )

            if (dbProductLastUpdateSource == null) {
                logger.warn("Cannot find last update source for product $productToken")
                return@callPrimary AttributionResult.SKIPPED(
                    "No last update source found for product $productToken",
                )
            }

            val issueProductVersion = dbIssue.fieldLastChangedOnProductVersion
            val updatedProductVersion = dbProductLastUpdateSource.updatedProductVersion

            if (issueProductVersion <= updatedProductVersion) {
                return@callPrimary AttributionResult.SKIPPED(
                    "Listing issue product version $issueProductVersion does not match last update" +
                        "source product version $updatedProductVersion for $productToken",
                )
            }

            dbIssue.setIssueResolution(
                session = session,
                resolvedBy = dbProductLastUpdateSource.updatedBy,
                resolvedWith = dbProductLastUpdateSource.updatedWith,
            )

            return@callPrimary AttributionResult.ATTRIBUTED
        }

        return if (result is AttributionResult.SKIPPED) JobRun.skip(result.message) else JobRun.done()
    }
}

/** Was attribution data applied */
sealed interface AttributionResult {
    /** Success */
    object ATTRIBUTED

    /** Update source not found or stale */
    data class SKIPPED(
        val message: String,
    ) : AttributionResult
}

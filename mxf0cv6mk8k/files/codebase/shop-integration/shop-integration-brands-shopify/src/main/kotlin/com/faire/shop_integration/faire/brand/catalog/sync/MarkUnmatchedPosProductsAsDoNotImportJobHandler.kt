package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job handler to set the import preference for all unmatched products as Do Not Import for Shopify Auto-Sync Migration.
 */
@OperationalDoc(
    purpose = """
        Records a do-not-import preference for every unmatched Shopify product of a brand during the Shopify Sales
        Channel auto-sync migration, so those products are kept out of the Faire catalog until the brand opts them in.
    """,
    failureImpact = """
        The job is retried by the queue. While it keeps failing, unmatched products have no preference and may be
        treated as importable. No Faire catalog data is written by this job and brands see no error.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class MarkUnmatchedPosProductsAsDoNotImportJobHandler @Inject internal constructor(
    private val posProductImportPreferenceService: PosProductImportPreferenceService,
) : JobHandler<MarkUnmatchedPosProductsAsDoNotImportJob> {
    override fun handle(job: MarkUnmatchedPosProductsAsDoNotImportJob): JobRun {
        posProductImportPreferenceService.markUnmatchedProductsNotImportToFaire(job.posLinkId)
        return JobRun.done()
    }
}

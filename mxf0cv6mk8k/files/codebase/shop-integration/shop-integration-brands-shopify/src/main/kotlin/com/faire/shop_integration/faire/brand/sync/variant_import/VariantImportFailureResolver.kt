package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.sync.content_sync.isSkippableContentSyncFailure
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult.Failed
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal object VariantImportFailureResolver {
    fun resolve(
        posProductId: Id<DbPosProduct>,
        failed: Failed,
    ): JobRun {
        if (failed.retriable) {
            return JobRun.retry(failed.reason)
        }

        val failure = failed.apiFailureException.failure
        if (!failure.isSkippableContentSyncFailure) {
            return JobRun.abort(failed.reason)
        }

        return JobRun.skip(
            "Skipping variant import for pos product $posProductId due to non-retryable failure " +
                "(${failure.reason}): ${failed.reason}",
        )
    }
}

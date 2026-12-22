package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.TokenType
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult.Failed
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult.Imported
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult.LockUnavailable
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult.NotImported
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val LOCK_UNAVAILABLE_RETRY_DELAY: Duration = Duration.ofMinutes(1)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportJobHandler @Inject internal constructor(
    private val posProductOptionImporter: BrandPosProductOptionImporter,
) : TokenScopedJobHandler<TokenType.RETAILER_POS_BRAND_LINK, BrandPosProductOptionImportJob>() {
    override fun handleInTokenScope(job: BrandPosProductOptionImportJob): JobRun {
        val importResult = posProductOptionImporter.importPosProductOptions(
            brandLinkToken = job.brandLinkToken,
            posProductId = job.posProductId,
            targetFaireProductToken = job.targetFaireProductToken,
        )

        return when (importResult) {
            is Imported -> JobRun.done("Imported variants for pos product ${job.posProductId}")
            is NotImported -> JobRun.skip(importResult.reason)
            is LockUnavailable -> JobRun.tryLater(
                message = "Variant import lock unavailable for pos product ${job.posProductId}: ${importResult.reason}",
                duration = LOCK_UNAVAILABLE_RETRY_DELAY,
            )
            is Failed -> VariantImportFailureResolver.resolve(job.posProductId, importResult)
        }
    }
}

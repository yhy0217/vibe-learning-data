package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ExpireBrandCatalogImportJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@Singleton
internal class ExpireBrandCatalogImportJobHandler @Inject internal constructor(
    private val brandCatalogImportService: BrandCatalogImportService,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, ExpireBrandCatalogImportJob>() {

    override fun handleInTokenScope(job: ExpireBrandCatalogImportJob): JobRun {
        brandCatalogImportService.expireImport(job.importToken)
        return JobRun.done()
    }
}

package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Scoped text-content backfill child job. Uses a dedicated job type so mixed-version workers that do not
 * understand [FaireProductContentChangedJob.fields] cannot deserialize this payload as an unscoped backfill.
 */
internal data class FaireProductScopedContentChangedJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
    val fields: Set<ContentSyncField>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductScopedContentChangedJobHandler @Inject internal constructor(
    private val faireProductContentChangedJobHandler: FaireProductContentChangedJobHandler,
) : JobHandler<FaireProductScopedContentChangedJob> {
    override fun handle(job: FaireProductScopedContentChangedJob): JobRun {
        return faireProductContentChangedJobHandler.handle(
            FaireProductContentChangedJob(
                brandLinkToken = job.brandLinkToken,
                posProductId = job.posProductId,
                changeSet = null,
                pushAllContent = true,
                fields = job.fields,
            ),
        )
    }
}

/**
 * Scoped image backfill child job. Uses a dedicated job type so mixed-version workers that do not
 * understand [FaireProductImagesChangedJob.fields] cannot deserialize this payload as an unscoped backfill.
 */
internal data class FaireProductScopedImagesChangedJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
    val fields: Set<ContentSyncField>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductScopedImagesChangedJobHandler @Inject internal constructor(
    private val faireProductImagesChangedJobHandler: FaireProductImagesChangedJobHandler,
) : JobHandler<FaireProductScopedImagesChangedJob> {
    override fun handle(job: FaireProductScopedImagesChangedJob): JobRun {
        return faireProductImagesChangedJobHandler.handle(
            FaireProductImagesChangedJob(
                brandLinkToken = job.brandLinkToken,
                posProductId = job.posProductId,
                changeSet = null,
                pushAllImages = true,
                fields = job.fields,
            ),
        )
    }
}

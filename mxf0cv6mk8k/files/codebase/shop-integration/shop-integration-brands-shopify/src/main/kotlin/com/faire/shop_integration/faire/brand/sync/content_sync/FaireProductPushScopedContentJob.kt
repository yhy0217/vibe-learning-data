package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Scoped content backfill published when per-field settings enable new fields. Uses a dedicated job type so
 * mixed-version workers that do not understand [FaireProductPushAllContentJob.fields] cannot deserialize this
 * payload as an unscoped backfill.
 */
internal data class FaireProductPushScopedContentJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val fields: Set<ContentSyncField>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductPushScopedContentJobHandler @Inject internal constructor(
    private val faireProductPushAllContentJobFanOut: FaireProductPushAllContentJobFanOut,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireProductPushScopedContentJob>() {
    override fun handleInTokenScope(job: FaireProductPushScopedContentJob): JobRun {
        return faireProductPushAllContentJobFanOut.fanOut(
            FaireProductPushAllContentJob(
                brandLinkToken = job.brandLinkToken,
                fields = job.fields,
            ),
        )
    }
}

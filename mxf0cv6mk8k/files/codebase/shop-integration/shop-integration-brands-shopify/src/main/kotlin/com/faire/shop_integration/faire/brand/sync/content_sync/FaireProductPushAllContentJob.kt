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
 * This job is published when content sync settings are turned on for a brand to re-sync content for all matched
 * products. When [fields] is null, all content is re-synced; otherwise only the given fields are in scope. The
 * handler delegates to [FaireProductPushAllContentJobFanOut], which fans this job out into a scoped
 * content/images job per matched product.
 */
internal data class FaireProductPushAllContentJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val pushImagesOnly: Boolean? = false,
    val fields: Set<ContentSyncField>? = null,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken = brandLinkToken
}

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductPushAllContentJobHandler @Inject internal constructor(
    private val faireProductPushAllContentJobFanOut: FaireProductPushAllContentJobFanOut,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, FaireProductPushAllContentJob>() {
    override fun handleInTokenScope(job: FaireProductPushAllContentJob): JobRun {
        return faireProductPushAllContentJobFanOut.fanOut(job)
    }
}

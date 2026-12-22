package com.faire.shop_integration.link.brand

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UnlinkBrandShopifySalesChannelJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val brandLinkManager: BrandLinkManager,
) : JobHandler<UnlinkBrandShopifySalesChannelJob> {
    override fun handle(job: UnlinkBrandShopifySalesChannelJob): JobRun {
        val activeBrandLinkTokens = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findAllActiveByBrandToken(session, job.brandToken).map { it.token }
        }

        if (activeBrandLinkTokens.toSet() != job.brandLinkTokens.toSet()) {
            return JobRun.skip(
                "Active Shopify sales channel brand links changed since the unlink was queued " +
                    "[brand=${job.brandToken}, queued=${job.brandLinkTokens}, current=$activeBrandLinkTokens]",
            )
        }

        logger.info { "Unlinking Shopify sales channel [brand=${job.brandToken}, reason=${job.reason}]" }

        brandLinkScoping.inFaireBrandScope(job.brandToken, useReplica = false) {
            brandLinkManager.unlinkFromShopifySalesChannel()
        }

        return JobRun.done()
    }
}

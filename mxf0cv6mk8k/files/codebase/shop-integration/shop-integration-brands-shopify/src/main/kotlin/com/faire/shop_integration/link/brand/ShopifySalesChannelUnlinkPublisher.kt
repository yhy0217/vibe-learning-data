package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.BlacklistRequest.BlacklistAction
import com.faire.proto.data.BlacklistRequest.BlacklistAction.ACTIVE_BRAND
import com.faire.proto.data.Brand
import com.faire.proto.data.Brand.State.REJECTED_FOR_FRAUD
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_BLACKLISTED
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_REJECTED_FOR_FRAUD
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelUnlinkPublisher @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) {
    fun publishIfRejectedForFraud(session: ReadSession, brandToken: Token<BRAND>, brandState: Brand.State) {
        if (brandState != REJECTED_FOR_FRAUD) {
            return
        }

        publishIfBrandHasActiveLink(session, brandToken, BRAND_REJECTED_FOR_FRAUD)
    }

    fun publishIfBrandBlacklisted(
        session: ReadSession,
        brandToken: Token<BRAND>,
        action: BlacklistAction,
        removedFromBlacklist: Boolean,
    ) {
        if (action != ACTIVE_BRAND || removedFromBlacklist) {
            return
        }

        publishIfBrandHasActiveLink(session, brandToken, BRAND_BLACKLISTED)
    }

    private fun publishIfBrandHasActiveLink(session: ReadSession, brandToken: Token<BRAND>, reason: Reason) {
        val brandLinkTokens = BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).map { it.token }
        if (brandLinkTokens.isEmpty()) {
            return
        }

        logger.info {
            "Publishing Shopify sales channel unlink [brand=$brandToken, links=$brandLinkTokens, reason=$reason]"
        }
        jobPublisher.publish(
            UnlinkBrandShopifySalesChannelJob(
                brandToken = brandToken,
                brandLinkTokens = brandLinkTokens,
                reason = reason,
            ),
        )
    }
}

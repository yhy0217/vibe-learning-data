package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.core.common.OperationalDoc
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.ShopifyMissingDraftsSummaryResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@OperationalDoc(
    purpose = """
        Returns summary counts and thumbnails for the "missing drafts" bestseller nudge — Shopify
        bestsellers that only exist as unpublished/draft products on Faire — so the brand dashboard
        can surface a nudge banner.
    """,
    failureImpact = """
        The nudge banner fails to load or is hidden for the brand; this is a read-only query the
        client can retry. No financial or downstream data impact.
    """,
)
@Singleton
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsSummaryAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val shopifyMissingDraftsService: ShopifyMissingDraftsService,
) : WebAction {
    @Get("$API_BRAND_PATH/shopify/summary")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun getMissingDraftsSummary(): ShopifyMissingDraftsSummaryResponse {
        brandLinkManager.verifyStateIsLinked()

        return shopifyMissingDraftsService.summary(
            brandToken = linkScoping.faireBrandToken,
            brandLinkToken = linkScoping.brandLinkToken,
            brandLinkId = linkScoping.brandLinkId,
        )
    }
}

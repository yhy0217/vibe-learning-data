package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.DismissShopifyMissingDraftRequest
import com.faire.shop_integration.DismissShopifyMissingDraftResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@OperationalDoc(
    purpose = """
        Lets a Shopify-linked brand dismiss (keep as draft, or delete) a product surfaced by the
        "missing drafts" bestseller nudge, which flags Shopify bestsellers that only exist as
        unpublished/draft products on Faire.
    """,
    failureImpact = """
        The brand sees an error toast and the product remains in the missing-drafts list; the
        client can safely retry the request. No financial or downstream data impact — the
        dismissal write is idempotent and skipped if a delete dismissal already exists.
    """,
)
@Singleton
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class DismissShopifyMissingDraftAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val shopifyMissingDraftsDismissService: ShopifyMissingDraftsDismissService,
) : WebAction {
    @Post("$API_BRAND_PATH/shopify/dismiss")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun dismissMissingDraft(
        @RequestBody request: DismissShopifyMissingDraftRequest,
    ): DismissShopifyMissingDraftResponse {
        brandLinkManager.verifyStateIsLinked()

        val faireProductToken = requireRequestNotNull(request.faireProductToken) {
            "faireProductToken is required"
        }.toToken<PRODUCT>()
        val actionType = requireRequestNotNull(request.actionType) { "actionType is required" }

        return shopifyMissingDraftsDismissService.dismiss(
            brandToken = linkScoping.faireBrandToken,
            brandLinkId = linkScoping.brandLinkId,
            faireProductToken = faireProductToken,
            actionType = actionType,
        )
    }
}

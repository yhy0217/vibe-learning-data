package com.faire.shop_integration.link.internal

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.CatalogsAccess
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledRequest
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledResponse
import com.faire.retailers.pos.internal.RetailersPosInternalGetBrandInventorySyncEnabledBlockingServer
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.actions.WebAction

/**
 * Internal RPC endpoint to check if a brand has Shopify inventory sync enabled.
 *
 * Used by catalogs to suppress OOS-to-preorder banners for brands with active inventory sync.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InternalGetBrandInventorySyncEnabledBlockingServer @Inject constructor(
    private val transactor: Transactor,
) : WebAction, RetailersPosInternalGetBrandInventorySyncEnabledBlockingServer {

    /**
     * Checks if a brand has inventory sync enabled on their active Shopify integration.
     *
     * @param request Contains the brand token to check
     * @return Response with inventorySyncEnabled (true if brand has active link with inventory sync on)
     * @throws BadRequestException if brandToken is missing from request
     */
    @CatalogsAccess
    @LogRequest
    override fun GetBrandInventorySyncEnabled(
        request: GetBrandInventorySyncEnabledRequest,
    ): GetBrandInventorySyncEnabledResponse {
        val brandToken = request.brandToken?.toToken<BRAND>()
            ?: throw BadRequestException("brand token required")

        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)

            GetBrandInventorySyncEnabledResponse(
                inventorySyncEnabled = dbBrandLink?.inventory_sync_enabled ?: false,
            )
        }
    }
}

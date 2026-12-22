package com.faire.shop_integration.link.internal

import com.faire.api.requireRequestNotNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.retailers.pos.internal.GetBrandTokenFromShopIdRequest
import com.faire.retailers.pos.internal.GetBrandTokenFromShopIdResponse
import com.faire.retailers.pos.internal.RetailersPosInternalGetBrandTokenFromShopIdBlockingServer
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyShopIdQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.FAIRE_DIRECT)
internal class InternalGetBrandTokenFromShopIdBlockingServer @Inject constructor(
    private val transactor: Transactor,
) : WebAction, RetailersPosInternalGetBrandTokenFromShopIdBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun GetBrandTokenFromShopId(request: GetBrandTokenFromShopIdRequest): GetBrandTokenFromShopIdResponse {
        val shopId = requireRequestNotNull(request.shopId) { "Shop ID required" }
        return transactor.callReplicaReadOnly { session ->
            val posLinkTokens = ShopifyShopIdQueries.findAllPosLinkTokensByShopIdForBrandApp(session, shopId)
            val brandToken = BrandLinkQueries.findActiveByPosLinkTokens(session, posLinkTokens)?.faire_brand?.token
            GetBrandTokenFromShopIdResponse(brandToken = brandToken?.id)
        }
    }
}

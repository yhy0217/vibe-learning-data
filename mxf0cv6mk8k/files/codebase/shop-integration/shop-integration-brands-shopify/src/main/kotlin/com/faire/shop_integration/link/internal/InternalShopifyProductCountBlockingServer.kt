package com.faire.shop_integration.link.internal

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.BrandsAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.retailers.pos.internal.GetShopifyProductCountRequest
import com.faire.retailers.pos.internal.GetShopifyProductCountResponse
import com.faire.retailers.pos.internal.RetailersPosInternalGetShopifyProductCountBlockingServer
import com.faire.shop_integration.match.BrandPosCatalogSearcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class InternalShopifyProductCountBlockingServer @Inject constructor(
    private val brandPosCatalogSearcher: BrandPosCatalogSearcher,
) : WebAction, RetailersPosInternalGetShopifyProductCountBlockingServer {
    @BackendAccess
    @BrandsAccess
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun GetShopifyProductCount(request: GetShopifyProductCountRequest): GetShopifyProductCountResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) { "Brand token missing" }
        val productCount = brandPosCatalogSearcher.countShopifyProductsForBrand(brandToken)
        return GetShopifyProductCountResponse(productCount = productCount)
    }
}

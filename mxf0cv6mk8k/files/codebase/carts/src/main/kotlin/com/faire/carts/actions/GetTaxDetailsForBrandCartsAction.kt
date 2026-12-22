package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.proto.BrandCartTaxDetails
import com.faire.carts.proto.CartsServiceGetTaxDetailsForBrandCartsBlockingServer
import com.faire.carts.proto.GetTaxDetailsForBrandCartsRequest
import com.faire.carts.proto.GetTaxDetailsForBrandCartsResponse
import com.faire.carts.taxes.TaxDetailsService
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class GetTaxDetailsForBrandCartsAction @Inject constructor(
    private val taxDetailsService: TaxDetailsService,
) : WebAction, CartsServiceGetTaxDetailsForBrandCartsBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun GetTaxDetailsForBrandCarts(
        request: GetTaxDetailsForBrandCartsRequest,
    ): GetTaxDetailsForBrandCartsResponse {
        val cartToken = requireRequestNotNull(request.cartToken?.toToken<CART>()) {
            "Missing cart token"
        }
        val brandTokens = request.brandTokens.mapToSet { it.toToken<BRAND>() }

        val taxDetailsByBrand = taxDetailsService.getTaxDetailsForBrandCarts(cartToken, brandTokens)

        return GetTaxDetailsForBrandCartsResponse(
            brandCartTaxDetails = taxDetailsByBrand.map { (brandToken, taxDetails) ->
                BrandCartTaxDetails(
                    brandToken = brandToken.id,
                    taxDetails = taxDetails,
                )
            },
        )
    }
}

package com.faire.shipping.pallet_shipping.endpoint.brand_eligibility

import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.pallet_shipping.service.brand_eligibility.PalletShippingBrandEligibilityResolver
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcRequest
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetPalletShippingBrandEligibilityBlockingServer
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetPalletShippingBrandEligibilityRPCAction @Inject constructor(
    private val brandEligibilityResolver: PalletShippingBrandEligibilityResolver,
) : WebAction, ShippingRPCServiceApisGetPalletShippingBrandEligibilityBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @LogRequest
    override fun GetPalletShippingBrandEligibility(
        request: GetPalletShippingBrandEligibilityRpcRequest,
    ): GetPalletShippingBrandEligibilityRpcResponse {
        val brandTokens = request.brandTokens.mapToSet { it.toToken<BRAND>() }
        return GetPalletShippingBrandEligibilityRpcResponse(
            eligibleByBrandToken = brandEligibilityResolver.isEligible(brandTokens)
                .mapKeys { (brandToken, _) -> brandToken.id },
        )
    }
}

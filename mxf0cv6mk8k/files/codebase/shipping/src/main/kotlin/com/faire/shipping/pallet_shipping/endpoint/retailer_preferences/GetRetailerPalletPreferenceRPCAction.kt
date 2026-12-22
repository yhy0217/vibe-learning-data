package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.common.TokenType.ADDRESS
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.pallet_shipping.service.retailer_preferences.RetailerPalletPreferenceService
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcRequest
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetRetailerPalletPreferenceBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetRetailerPalletPreferenceRPCAction @Inject constructor(
    private val retailerPalletPreferenceService: RetailerPalletPreferenceService,
) : WebAction, ShippingRPCServiceApisGetRetailerPalletPreferenceBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetRetailerPalletPreference(
        request: GetRetailerPalletPreferenceRpcRequest,
    ): GetRetailerPalletPreferenceRpcResponse {
        val addressToken = requireNotNull(request.addressToken) { "addressToken is required" }.toToken<ADDRESS>()
        return GetRetailerPalletPreferenceRpcResponse(
            preference = retailerPalletPreferenceService.getPalletPreference(addressToken),
        )
    }
}

package com.faire.carts.actions

import com.faire.carts.CartBasicInfoService
import com.faire.carts.proto.CartsServiceGetCartBasicInfoBlockingServer
import com.faire.carts.proto.GetCartBasicInfoRequest
import com.faire.carts.proto.GetCartBasicInfoResponse
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART)
internal class GetCartBasicInfoAction @Inject constructor(
    private val cartBasicInfoService: CartBasicInfoService,
) : WebAction, CartsServiceGetCartBasicInfoBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun GetCartBasicInfo(request: GetCartBasicInfoRequest): GetCartBasicInfoResponse {
        val token = requireNotNull(request.token) { "token is required" }
        val cartBasicInfo = cartBasicInfoService.getCartBasicInfo(token.toToken())
        return GetCartBasicInfoResponse(
            token = cartBasicInfo.token.id,
            active = cartBasicInfo.active,
            requestedShipDates = cartBasicInfo.requestedShipDates,
            retailerToken = cartBasicInfo.retailerToken?.id,
            isForPurchaseOrder = cartBasicInfo.isForPurchaseOrder,
            version = cartBasicInfo.version,
        )
    }
}

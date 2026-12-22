package com.faire.shipments.insurance.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole.MAKER
import com.faire.shipments.insurance.api.ShipmentInsuranceApiService
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcRequest
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetShipmentInsuranceRateBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetShipmentInsuranceRateRPCAction @Inject constructor(
    private val shipmentInsuranceApiService: ShipmentInsuranceApiService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction, ShippingRPCServiceApisGetShipmentInsuranceRateBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @LogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun GetShipmentInsuranceRate(
        request: GetShipmentInsuranceRateRpcRequest,
    ): GetShipmentInsuranceRateRpcResponse {
        val brandToken = sessionDataProvider.get()?.brandToken ?: throw unauthorized()
        return shipmentInsuranceApiService.getInsuranceRate(request, brandToken)
    }
}

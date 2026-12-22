package com.faire.shipments.insurance.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole.MAKER
import com.faire.shipments.insurance.api.ShipmentInsuranceApiService
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.proto.BuyShipmentInsuranceRpcRequest
import com.faire.shipping.proto.BuyShipmentInsuranceRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuyShipmentInsuranceBlockingServer
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class BuyShipmentInsuranceRPCAction @Inject constructor(
    private val shipmentInsuranceApiService: ShipmentInsuranceApiService,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction, ShippingRPCServiceApisBuyShipmentInsuranceBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @LogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun BuyShipmentInsurance(request: BuyShipmentInsuranceRpcRequest): BuyShipmentInsuranceRpcResponse {
        // Route the shipment value-of-goods + insurance writes to the shipments' owner database before
        // the downstream service touches the DB (the writes happen across shared insurance services).
        shipmentOwnerRouter.routeByShipmentOwners(request.shipmentTokens.map { it.toToken<SHIPMENT>() })
        return shipmentInsuranceApiService.buyInsurance(request)
    }
}

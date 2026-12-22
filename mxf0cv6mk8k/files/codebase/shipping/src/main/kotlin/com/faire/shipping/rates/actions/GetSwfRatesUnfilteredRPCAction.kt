package com.faire.shipping.rates.actions

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.rates.toGetShippingRatesRequest
import com.faire.shipments.service.ShipmentService
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.proto.GetSwfRatesRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesUnfilteredBlockingServer
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetSwfRatesUnfilteredRPCAction @Inject constructor(
    private val shipmentService: ShipmentService,
    private val migratingEntityRouter: MigratingEntityRouter,
) : WebAction, ShippingRPCServiceApisGetSwfRatesUnfilteredBlockingServer {

    @BackendAccess
    @LogResponse
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @EndpointPriority(Priority.CRITICAL)
    @DoNotLogRequest
    override fun GetSwfRatesUnfiltered(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse {
        val shippingRatesRequest = request.toGetShippingRatesRequest()
        val userIdentifier = shippingRatesRequest.orderContext.shipperInformation.userIdentifier
        if (userIdentifier.isTokenOf(TokenType.BRAND)) {
            migratingEntityRouter.route(MainShippingDbMigrationConfiguration, userIdentifier.toToken<BRAND>())
        } else {
            logger.warn(
                "Expected a brand token as the SwF rates userIdentifier; defaulting to no DB routing",
                CustomLogDetails.metadata("userIdentifier" to userIdentifier),
            )
        }

        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = shippingRatesRequest,
            shouldFilter = false,
        )
        return GetSwfRatesRpcResponse(rates = response.rates, messages = response.messages)
    }
}

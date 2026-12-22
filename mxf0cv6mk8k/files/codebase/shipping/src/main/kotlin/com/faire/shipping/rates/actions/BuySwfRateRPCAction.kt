package com.faire.shipping.rates.actions

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.rates.toBuySwfRateRequest
import com.faire.shipments.rates.toRpcResponse
import com.faire.shipments.service.ShipWithFaireRateBuyer
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.proto.BuySwfRateRpcRequest
import com.faire.shipping.proto.BuySwfRateRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuySwfRateBlockingServer
import com.faire.shipping.shipments.actions.ShipmentEventDataBuilder
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class BuySwfRateRPCAction @Inject constructor(
    private val shipWithFaireRateBuyer: ShipWithFaireRateBuyer,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
    private val gson: Gson,
    invariantFactory: Invariant.Factory,
) : WebAction, ShippingRPCServiceApisBuySwfRateBlockingServer {

    private val invariant = invariantFactory.create(logger)

    @BackendAccess
    // deadline needs to be at least as long as the easypost client timeout
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @EndpointPriority(Priority.CRITICAL)
    @DoNotLogRequest
    override fun BuySwfRate(request: BuySwfRateRpcRequest): BuySwfRateRpcResponse {
        val buySwfRateRequest = request.toBuySwfRateRequest()
        val brandToken = buySwfRateRequest.brandToken
        if (brandToken.id.isTokenOf(TokenType.BRAND)) {
            migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandToken)
        } else {
            invariant.recordInvariantViolationWithKey(
                "swf-buy-rate-non-brand-token",
                "Expected a brand token as the SwF buy-rate brandToken; defaulting to no DB routing",
                logMetadata = mapOf("brandToken" to brandToken.id),
            )
        }

        val result = shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(buySwfRateRequest)
        return result
            .copy(shipmentEvents = shipmentEventDataBuilder.loadReplicatedEvents(result.shipmentEvents))
            .toRpcResponse(gson)
    }
}

package com.faire.shipping.rates.actions

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipments.rates.toGetSwfRatesForReportingRequest
import com.faire.shipments.service.ShipmentService
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesForReportingRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesForReportingBlockingServer
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetSwfRatesForReportingRPCAction @Inject constructor(
    private val shipmentService: ShipmentService,
    private val migratingEntityRouter: MigratingEntityRouter,
    invariantFactory: Invariant.Factory,
) : WebAction, ShippingRPCServiceApisGetSwfRatesForReportingBlockingServer {

    private val invariant = invariantFactory.create(logger)

    @BackendAccess
    @LogResponse
    @Deadline(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS, TimeUnit.SECONDS)
    @EndpointPriority(Priority.NORMAL)
    @DoNotLogRequest
    override fun GetSwfRatesForReporting(
        request: GetSwfRatesForReportingRpcRequest,
    ): GetSwfRatesForReportingRpcResponse {
        val reportingRequest = request.toGetSwfRatesForReportingRequest()
        val brandToken = reportingRequest.brandToken
        if (brandToken.id.isTokenOf(TokenType.BRAND)) {
            migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandToken)
        } else {
            invariant.recordInvariantViolationWithKey(
                "swf-rates-for-reporting-non-brand-token",
                "Expected a brand token as the SwF for-reporting brandToken; defaulting to no DB routing",
                logMetadata = mapOf("brandToken" to brandToken.id),
            )
        }

        val response = shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(reportingRequest)
        return GetSwfRatesForReportingRpcResponse(rates = response.rates, messages = response.messages)
    }
}

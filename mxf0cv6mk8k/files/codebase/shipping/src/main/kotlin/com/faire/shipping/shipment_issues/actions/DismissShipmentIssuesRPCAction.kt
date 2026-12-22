package com.faire.shipping.shipment_issues.actions

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentIssueQueries
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.proto.DismissShipmentIssuesRpcRequest
import com.faire.shipping.proto.DismissShipmentIssuesRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisDismissShipmentIssuesBlockingServer
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class DismissShipmentIssuesRPCAction @Inject constructor(
    private val clock: Clock,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val gson: Gson,
    private val wireAdapter: WireAdapter,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction, ShippingRPCServiceApisDismissShipmentIssuesBlockingServer {

    @BackendAccess
    @LogResponse
    @LogRequest
    override fun DismissShipmentIssues(
        request: DismissShipmentIssuesRpcRequest,
    ): DismissShipmentIssuesRpcResponse {
        val shipmentTokens: List<Token<SHIPMENT>> = request.shipmentTokens.map { it.toToken() }

        val dismissedEvents = shipmentOwnerRouter.mapEachShipmentOwnerBucket(shipmentTokens, { it }) { bucket ->
            transactor.callPrimary { session ->
                val dbIssuesByShipmentToken = ShipmentIssueQueries.findActiveByShipmentTokens(
                    session = session,
                    shipmentTokens = bucket.distinct(),
                    issueType = request.issueType,
                ).groupBy { it.shipmentToken }
                val issuesToDismiss = bucket.flatMap { shipmentToken ->
                    dbIssuesByShipmentToken[shipmentToken].orEmpty()
                }

                val now = clock.currentDateTime()
                for (issue in issuesToDismiss) {
                    issue.dismissedAt = now
                    session.update(issue)
                }

                // Build events inside the transaction while entities are still session-attached.
                issuesToDismiss.map { it.getEvent(wireAdapter) }
            }
        }.flatten()

        return DismissShipmentIssuesRpcResponse(
            shipmentIssueEventsJson = if (dismissedEvents.isEmpty()) null else gson.toJson(dismissedEvents),
        )
    }
}

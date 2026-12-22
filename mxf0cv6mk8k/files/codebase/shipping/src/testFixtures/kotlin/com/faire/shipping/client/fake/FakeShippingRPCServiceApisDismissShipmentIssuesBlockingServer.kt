package com.faire.shipping.client.fake

import com.faire.common.TokenType
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.gson.adapters.DateTimeTypeAdapter
import com.faire.core.gson.adapters.TokenTypeAdapter
import com.faire.shipping.client.getShipmentIssueEvents
import com.faire.shipping.client.updateShipmentIssue
import com.faire.shipping.proto.DismissShipmentIssuesRpcRequest
import com.faire.shipping.proto.DismissShipmentIssuesRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisDismissShipmentIssuesBlockingServer
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Fake [DismissShipmentIssues] RPC backed by the [ServiceEventFixture] rather than shipping-migrating's
 * `ShipmentIssueQueries`/`DbShipmentIssue`. Mirrors `DismissShipmentIssuesRPCAction`: dismiss the active
 * issues for the requested shipments (optionally filtered by type), in request-token order. Republishing
 * each dismissed event drives the replicated `DbReplicatedShipmentIssue` row's `dismissedAt` via the test
 * replication consumer.
 *
 * The dismissed events are serialized into `shipmentIssueEventsJson` to match the production payload shape.
 * A local [Gson] registers the same [DateTimeTypeAdapter]/[TokenTypeAdapter] the app uses, so we neither
 * depend on an injected app Gson (absent from minimal test injectors) nor choke on Joda `DateTime`.
 */
@Singleton
class FakeShippingRPCServiceApisDismissShipmentIssuesBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) : ShippingRPCServiceApisDismissShipmentIssuesBlockingServer {
    private val gson: Gson = GsonBuilder()
        .registerTypeAdapter(DateTime::class.java, DateTimeTypeAdapter())
        .registerTypeHierarchyAdapter(TokenType::class.java, TokenTypeAdapter())
        .create()

    override fun DismissShipmentIssues(
        request: DismissShipmentIssuesRpcRequest,
    ): DismissShipmentIssuesRpcResponse {
        val shipmentTokens = request.shipmentTokens.map { it.toToken<SHIPMENT>() }
        val shipmentTokenSet = shipmentTokens.toSet()
        val activeIssuesByShipmentToken = serviceEventFixture.getShipmentIssueEvents()
            .filter { it.dismissedAt == null }
            .filter { request.issueType == null || it.issueType == request.issueType }
            .filter { it.shipmentToken in shipmentTokenSet }
            .groupBy { it.shipmentToken }
        val issuesToDismiss = shipmentTokens.distinct().flatMap { activeIssuesByShipmentToken[it].orEmpty() }

        if (issuesToDismiss.isEmpty()) {
            return DismissShipmentIssuesRpcResponse(shipmentIssueEventsJson = null)
        }

        val now = serviceEventFixture.clock.currentDateTime()
        val dismissedEvents = issuesToDismiss.map { event ->
            serviceEventFixture.updateShipmentIssue(event.token) { it.copy(dismissedAt = now) }
        }

        return DismissShipmentIssuesRpcResponse(
            shipmentIssueEventsJson = gson.toJson(dismissedEvents),
        )
    }
}

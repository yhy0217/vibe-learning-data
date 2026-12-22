package com.faire.shipping.shipments.actions

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentCancellationService
import com.faire.shipments.documents.ShipmentDocumentService
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.pickups.jobs.CancelPickupsForCancelledShipmentsJob
import com.faire.shipping.proto.CancelShipmentsRpcRequest
import com.faire.shipping.proto.CancelShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCancelShipmentsBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CancelShipmentsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentCancellationService: ShipmentCancellationService,
    private val shipmentDocumentService: ShipmentDocumentService,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
    private val jobPublisher: JobPublisher,
) : WebAction,
    ShippingRPCServiceApisCancelShipmentsBlockingServer {

    @BackendAccess
    @LogRequest
    override fun CancelShipments(request: CancelShipmentsRpcRequest): CancelShipmentsRpcResponse {
        val brandOrderToken = requireRequestNotNullOrEmpty(request.brandOrderToken) { "brandOrderToken is required" }
            .toToken<BRAND_ORDER>()
        val shipmentTokens = request.shipmentTokens.map { it.toToken<SHIPMENT>() }
        requireRequest(shipmentTokens.isNotEmpty()) { "shipmentTokens must not be empty" }

        // Resolve the shipments' owner and route the cancellation writes (DbShippingShipment +
        // document batches) to its database before any DB access in this scope.
        shipmentOwnerRouter.routeByShipmentOwners(shipmentTokens)

        transactor.callPrimary { session ->
            val dbShipments = ShippingShipmentQueries.findByTokens(session, shipmentTokens)
            requireRequest(dbShipments.size == shipmentTokens.size) {
                "One or more shipment tokens were not found"
            }
            shipmentCancellationService.cancelShipments(
                session = session,
                shipments = dbShipments,
                allowShipmentsThatNeverShipped = request.allowShipmentsThatNeverShipped == true,
            )
            shipmentDocumentService.cancelBatchesForBrandOrder(
                session = session,
                brandOrderToken = brandOrderToken,
            )
        }

        jobPublisher.publish(
            CancelPickupsForCancelledShipmentsJob(
                brandOrderToken = brandOrderToken,
                shipmentTokens = shipmentTokens,
            ),
        )

        return CancelShipmentsRpcResponse()
    }
}

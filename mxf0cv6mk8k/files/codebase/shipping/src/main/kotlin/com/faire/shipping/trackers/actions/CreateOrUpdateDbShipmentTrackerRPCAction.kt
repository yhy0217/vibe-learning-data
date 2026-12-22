package com.faire.shipping.trackers.actions

import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerRequest
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCreateOrUpdateDbShipmentTrackerBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import org.joda.time.DateTime

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CreateOrUpdateDbShipmentTrackerRPCAction @Inject constructor(
    private val dbShipmentTrackerFactory: DbShipmentTrackerFactory,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction, ShippingRPCServiceApisCreateOrUpdateDbShipmentTrackerBlockingServer {

    @BackendAccess
    @LogResponse
    @DoNotLogRequest
    override fun CreateOrUpdateDbShipmentTracker(request: CreateOrUpdateDbShipmentTrackerRequest): CreateOrUpdateDbShipmentTrackerResponse {
        require(request.shipmentToken != null && request.shipmentTracker != null && request.nowMillis != null) {
            throw IllegalArgumentException("Missing required fields in request")
        }

        // Route the tracker write to the shipment owner's database before any DB access in this scope.
        shipmentOwnerRouter.routeByShipmentOwner(request.shipmentToken!!.toToken<SHIPMENT>())

        return transactor.callPrimary { session ->
            val shipment = ShippingShipmentQueries.findByToken(session, request.shipmentToken!!)
            val now = DateTime(request.nowMillis)

            val dbShipmentTracker = dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = request.shipmentTracker?.trackingCode,
                carrier = request.shipmentTracker?.carrier ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
                vendor = request.shipmentTracker?.vendor ?: ShipmentTrackingVendor.SHIPMENT_TRACKING_VENDOR_UNKNOWN,
                vendorTrackerId = request.shipmentTracker?.vendorTrackerId,
                vendorShipmentId = request.shipmentTracker?.vendorShipmentId,
                status = request.shipmentTracker?.status ?: TrackingStatus.UNKNOWN,
                shipment = shipment,
                trackingUrl = request.shipmentTracker?.trackingUrl,
                shipmentTracker = request.shipmentTracker!!,
                now = now,
            )
            val shipmentTracker = wireAdapter.toWire(dbShipmentTracker)
            CreateOrUpdateDbShipmentTrackerResponse(shipmentTracker)
        }
    }
}

package com.faire.shipping.shipments.actions

import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.shipments.ShipmentPhysicalMeasurementsQueries
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.GetShipmentMeasurementsRpcRequest
import com.faire.shipping.proto.GetShipmentMeasurementsRpcResponse
import com.faire.shipping.proto.ShipmentMeasurements
import com.faire.shipping.proto.ShippingRPCServiceApisGetShipmentMeasurementsBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetShipmentMeasurementsRPCAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : WebAction, ShippingRPCServiceApisGetShipmentMeasurementsBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetShipmentMeasurements(
        request: GetShipmentMeasurementsRpcRequest,
    ): GetShipmentMeasurementsRpcResponse {
        val shipmentTokens = request.shipmentTokens.map { it.toToken<SHIPMENT>() }
        val shipmentMeasurements = shipmentOwnerRouter.mapEachShipmentOwnerBucket(
            items = shipmentTokens,
            shipmentTokenOf = { it },
        ) { bucketTokens ->
            transactor.callPrimaryReadOnly { session ->
                val shipments = ShippingShipmentQueries.findByTokens(session, bucketTokens)
                val measurementRowsByShipmentToken = ShipmentPhysicalMeasurementsQueries.findByShipmentTokens(
                    session = session,
                    shipmentTokens = shipments.map { it.token },
                )
                shipments.map { shipment ->
                    val measurementRows = measurementRowsByShipmentToken[shipment.token].orEmpty()
                    ShipmentMeasurements(
                        shipmentToken = shipment.token.id,
                        measurements = shipment.physicalMeasurements?.toWire(wireAdapter),
                        latestMeasurementsSource = measurementRows.maxByOrNull { it.createdAt }?.source,
                        hasCarrierSourcedMeasurements = measurementRows.any {
                            it.source != ShipmentDataSource.FAIRE &&
                                it.physicalMeasurements.weight != null &&
                                it.physicalMeasurements.dimension != null
                        },
                    )
                }
            }
        }.flatten()
        return GetShipmentMeasurementsRpcResponse(shipmentMeasurements = shipmentMeasurements)
    }
}

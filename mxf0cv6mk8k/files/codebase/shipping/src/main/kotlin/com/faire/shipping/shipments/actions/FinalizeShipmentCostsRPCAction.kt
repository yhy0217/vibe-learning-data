package com.faire.shipping.shipments.actions

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipments.factory.FaireCosts
import com.faire.shipments.factory.ShipmentCostFinalizationRequest
import com.faire.shipments.factory.ShipmentEntityWriter
import com.faire.shipping.persistence.BrandOrderOwnerRouter
import com.faire.shipping.proto.FinalizeShipmentCostsRpcRequest
import com.faire.shipping.proto.FinalizeShipmentCostsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisFinalizeShipmentCostsBackendRequestBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * RPC entry point for the cost-finalization flow. Delegates to
 * [ShipmentEntityWriter.finalizeShipmentEntityCost], which applies state advancement,
 * Faire-cost writes, and per-shipment cost / tracking writes in a single shipping-side
 * transaction.
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class FinalizeShipmentCostsRPCAction @Inject constructor(
    private val shipmentEntityWriter: ShipmentEntityWriter,
    private val brandOrderOwnerRouter: BrandOrderOwnerRouter,
    private val shipmentEventDataBuilder: ShipmentEventDataBuilder,
) : WebAction,
    ShippingRPCServiceApisFinalizeShipmentCostsBackendRequestBlockingServer {

    @BackendAccess
    @LogRequest
    override fun FinalizeShipmentCostsBackendRequest(
        request: FinalizeShipmentCostsRpcRequest,
    ): FinalizeShipmentCostsRpcResponse {
        val brandOrderToken = requireRequestNotNull(request.brandOrderToken) {
            "brandOrderToken is required"
        }.toToken<BRAND_ORDER>()

        brandOrderOwnerRouter.routeByBrandOrderOwner(brandOrderToken)

        val faireCostsByShipmentToken = request.faireCostsByShipmentToken.associate { entry ->
            val shipmentToken = requireRequestNotNull(entry.shipmentToken) {
                "shipmentToken is required on FaireCostsByShipmentToken"
            }.toToken<SHIPMENT>()
            val faireCostInBrandCurrency = requireRequestNotNull(entry.faireCostInBrandCurrency) {
                "faireCostInBrandCurrency is required on FaireCostsByShipmentToken"
            }
            val faireCostInUsd = requireRequestNotNull(entry.faireCostInUsd) {
                "faireCostInUsd is required on FaireCostsByShipmentToken"
            }
            shipmentToken to FaireCosts(
                faireCostInBrandCurrency = faireCostInBrandCurrency,
                faireCostInUsd = faireCostInUsd,
            )
        }

        val shipmentEvents = shipmentEntityWriter.finalizeShipmentEntityCost(
            ShipmentCostFinalizationRequest(
                brandOrderToken = brandOrderToken,
                shipmentTokens = request.shipmentTokens.map { it.toToken() },
                shipmentUpdates = request.shipmentUpdates,
                faireCostsByShipmentToken = faireCostsByShipmentToken,
            ),
        )
        return FinalizeShipmentCostsRpcResponse(
            shipmentEvents = shipmentEventDataBuilder.loadShipmentEventData(shipmentEvents),
        )
    }
}

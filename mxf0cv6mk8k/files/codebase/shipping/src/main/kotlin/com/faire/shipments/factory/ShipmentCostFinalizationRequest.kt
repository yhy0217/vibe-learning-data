package com.faire.shipments.factory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.data.FaireMoney
import com.faire.shipping.proto.ShipmentToUpdate

/**
 * Inputs for [ShipmentEntityWriter.finalizeShipmentEntityCost].
 *
 * - [brandOrderToken]: tracing context for the cost-finalization log line; not read by the
 *   writes themselves.
 * - [shipmentTokens]: tokens of every shipment the cost-finalization flow should touch.
 * - [shipmentUpdates]: fully-built [ShipmentToUpdate] protos, one per shipment, ready to be
 *   applied by [ShipmentEntityWriter.updateShipment].
 * - [faireCostsByShipmentToken]: pre-computed Faire costs in brand currency / USD for
 *   `THIRD_PARTY_BILLING`. Empty for other fulfillment methods.
 */
data class ShipmentCostFinalizationRequest(
    val brandOrderToken: Token<BRAND_ORDER>,
    val shipmentTokens: List<Token<SHIPMENT>>,
    val shipmentUpdates: List<ShipmentToUpdate>,
    val faireCostsByShipmentToken: Map<Token<SHIPMENT>, FaireCosts>,
)

/** Pre-computed Faire cost in brand currency and USD for a single shipment. */
data class FaireCosts(
    val faireCostInBrandCurrency: FaireMoney,
    val faireCostInUsd: FaireMoney,
)

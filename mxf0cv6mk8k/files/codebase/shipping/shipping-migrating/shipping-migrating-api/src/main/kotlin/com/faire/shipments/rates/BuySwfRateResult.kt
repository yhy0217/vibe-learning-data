package com.faire.shipments.rates

import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.api.BuyShipWithFaireShippingRateResponse.PurchasedParcel
import com.faire.shipments.ShipmentEvent

data class BuySwfRateResult(
    val shipmentEvents: List<ShipmentEvent>,
    val carrier: String,
    val service: String,
    val shippingLabelCost: FaireMoney?,
    /** Includes packaging and handling, unlike [shippingLabelCost]. Null before the shipping service populates it. */
    val uncappedRetailerCostInRetailerCurrency: FaireMoney?,
    val purchasedParcels: List<PurchasedParcel>,
)

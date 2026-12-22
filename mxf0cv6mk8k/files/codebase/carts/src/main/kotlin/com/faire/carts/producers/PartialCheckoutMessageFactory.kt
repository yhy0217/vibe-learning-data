package com.faire.carts.producers

import com.faire.localization.StringTranslator
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.InformationMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PartialCheckoutMessageFactory @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun create(shipmentGroups: List<ShipmentGroup>): InformationMessage? {
        if (shipmentGroups.any { it.isCheckoutEligible == null }) {
            return null
        }
        val (eligible, underMinimum) = shipmentGroups.partition { it.isCheckoutEligible == true }
        if (eligible.isEmpty() || underMinimum.isEmpty()) {
            return null
        }
        val messagePrefix = eligible.singleOrNull()?.shortLabelFormatted
            ?.let { stringTranslator.get("cart.partial_checkout.ready_one", mapOf("shipment" to it)) }
            ?: stringTranslator.get("cart.partial_checkout.ready_many", mapOf("count" to eligible.size))
        return InformationMessage(
            messagePrefix = messagePrefix,
            text = stringTranslator.get(
                "cart.partial_checkout.other_shipments_under_minimum",
                mapOf("count" to underMinimum.size),
            ),
        )
    }
}

package com.faire.carts.producers

import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShipmentLabelFormatter @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun orderLabel(position: Int, count: Int): String {
        return stringTranslator.get("cart.shipment_group.order_label", mapOf("position" to position, "count" to count))
    }

    fun shortLabel(position: Int): String {
        return stringTranslator.get("cart.shipment_group.short_label", mapOf("position" to position))
    }
}

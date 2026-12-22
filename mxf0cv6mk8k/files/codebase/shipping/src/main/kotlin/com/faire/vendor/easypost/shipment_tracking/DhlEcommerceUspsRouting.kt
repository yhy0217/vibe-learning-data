package com.faire.vendor.easypost.shipment_tracking

import com.faire.shipments.ShipmentCarrier

private val USPS_IMPB_REGEX = Regex("(?:420[0-9]{5})?(9[234][0-9]{20})")

internal object DhlEcommerceUspsRouting {
    fun usesUsps(carrier: ShipmentCarrier?, trackingCode: String?): Boolean {
        return carrier == ShipmentCarrier.DHL_ECOMMERCE &&
            trackingCode != null &&
            isValidImpb(trackingCode)
    }

    private fun isValidImpb(trackingCode: String): Boolean {
        val packageIdentifier = USPS_IMPB_REGEX.matchEntire(trackingCode)?.groupValues?.get(1) ?: return false
        val weightedSum = packageIdentifier.indices.sumOf { index ->
            val weight = if (index % 2 == 0) 3 else 1
            packageIdentifier[index].digitToInt() * weight
        }
        return weightedSum % 10 == 0
    }
}

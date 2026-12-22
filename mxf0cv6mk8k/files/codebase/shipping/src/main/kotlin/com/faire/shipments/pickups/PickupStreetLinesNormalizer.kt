package com.faire.shipments.pickups

private const val MIN_CARRIER_STREET_LINE_LENGTH = 3

internal object PickupStreetLinesNormalizer {
    fun normalize(street1: String?, street2: String?): List<String> {
        val streetLines = listOfNotNull(street1, street2).mapNotNull { it.trim().ifEmpty { null } }
        val hasLineBelowCarrierMinimum = streetLines.any { it.length < MIN_CARRIER_STREET_LINE_LENGTH }
        return if (streetLines.size > 1 && hasLineBelowCarrierMinimum) {
            listOf(streetLines.joinToString(separator = " "))
        } else {
            streetLines
        }
    }
}

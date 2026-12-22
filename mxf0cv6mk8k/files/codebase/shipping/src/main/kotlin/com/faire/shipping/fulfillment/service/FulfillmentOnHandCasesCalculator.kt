package com.faire.shipping.fulfillment.service

internal object FulfillmentOnHandCasesCalculator {
    fun onHandCases(inventoryItem: InventoryItem, inFlightCases: FulfillmentInFlightCases): Long {
        val fulfillableQuantity = inventoryItem.fulfillableQuantity ?: return inventoryItem.onHandQuantity
        val shipbobExceptionCases = inventoryItem.exceptionQuantity ?: 0L
        val nonFaireExceptionCases = (shipbobExceptionCases - inFlightCases.exceptionCases).coerceAtLeast(0L)
        return (fulfillableQuantity - nonFaireExceptionCases + inFlightCases.normalCases).coerceAtLeast(0L)
    }
}

package com.faire.shipments.jobs.ups

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.MqJob

internal data class UpsLeadTnPersistShipmentFamilyJob(
    val leadTrackingNumberFromCsv: String,
    val childTrackingNumbers: List<String>,
    val nowMillis: Long,
    val resolved: ResolvedFamily?,
) : MqJob {
    internal data class ResolvedFamily(
        val inputTrackingNumber: String,
        val inputShipment: InputShipment,
        val existingShipmentTokensByTrackingNumber: Map<String, List<Token<SHIPMENT>>>,
    )

    internal data class InputShipment(
        val token: Token<SHIPMENT>,
        val isShipWithFaire: Boolean,
        val fulfillmentMethodName: String,
        val brandCurrencyCode: String?,
        val retailerCurrencyCode: String?,
        val brandOwnerToken: Token<BRAND>?,
        val originAddressToken: Token<ADDRESS>?,
        val destinationAddressToken: Token<ADDRESS>?,
    )
}

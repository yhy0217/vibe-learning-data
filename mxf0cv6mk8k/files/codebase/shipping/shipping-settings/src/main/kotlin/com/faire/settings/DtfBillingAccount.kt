package com.faire.settings

import com.faire.address.Country
import com.faire.proto.shipping.DtfBillingAccountIdEnum.DtfBillingAccountId
import com.faire.shipments.ShipmentCarrier

enum class DtfBillingAccount(
    val id: DtfBillingAccountId,
    val carrier: ShipmentCarrier,
    val accountNumber: String,
    val country: Country,
    val postalCode: String,
) {
    FEDEX_US(
        id = DtfBillingAccountId.FEDEX_US,
        carrier = ShipmentCarrier.FEDEX,
        accountNumber = "208232737",
        country = Country.USA,
        postalCode = "94103",
    ),
    UPS_US(
        id = DtfBillingAccountId.UPS_US,
        carrier = ShipmentCarrier.UPS,
        accountNumber = "C8347A",
        country = Country.USA,
        postalCode = "94103",
    ),
    DHL_UK(
        id = DtfBillingAccountId.DHL_UK,
        carrier = ShipmentCarrier.DHL_EXPRESS,
        accountNumber = "231838072",
        country = Country.GBR,
        postalCode = "GL50 2QJ",
    ),
    ;

    companion object {
        val defaultForEveryDestination: Set<DtfBillingAccountId> = setOf(FEDEX_US.id, UPS_US.id, DHL_UK.id)

        fun fromIds(ids: Set<DtfBillingAccountId>): List<DtfBillingAccount> = entries.filter { it.id in ids }
    }
}

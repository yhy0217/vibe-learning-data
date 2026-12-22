package com.faire.vendor.ups

import com.faire.common.Money
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.ups.UpsCreatePickupRequest.CreatePickupRequest.PickupPiece
import com.faire.proto.ups.UpsRateResult
import com.faire.vendor.ups.UpsPickupsApiClient.Companion.OVERWEIGHT_INDICATOR_NO
import com.faire.vendor.ups.UpsPickupsApiClient.Companion.OVERWEIGHT_INDICATOR_YES
import com.faire.vendor.ups.UpsPickupsApiClient.Companion.PICKUP_CONTAINER_CODE
import com.faire.vendor.ups.UpsPickupsApiClient.Companion.PICKUP_MAXIMUM_KG
import com.faire.vendor.ups.UpsPickupsApiClient.Companion.PICKUP_MAXIMUM_LBS
import org.joda.money.CurrencyUnit

private const val PICKUP_UNIT_OF_MEASUREMENT_LBS = "LBS"
private const val PICKUP_UNIT_OF_MEASUREMENT_KGS = "KGS"

internal fun List<ShipmentPickupItem>.getOverWeightIndicator(): String {
    val pickupItemsWeight = this.sumOf { it.weight?.toDoubleOrNull() ?: 0.0 }
    val isWeightInLbs = this.any { it.unitOfMeasurement == PICKUP_UNIT_OF_MEASUREMENT_LBS }
    val isWeightInKg = this.any { it.unitOfMeasurement == PICKUP_UNIT_OF_MEASUREMENT_KGS }

    val isOverweight = if (isWeightInLbs) {
        pickupItemsWeight > PICKUP_MAXIMUM_LBS
    } else if (isWeightInKg) {
        pickupItemsWeight > PICKUP_MAXIMUM_KG
    } else {
        false
    }

    return if (isOverweight) OVERWEIGHT_INDICATOR_YES else OVERWEIGHT_INDICATOR_NO
}

internal fun List<ShipmentPickupItem>.getPickupPieces(serviceCode: String): List<PickupPiece> {
    return this.map { pickupItem ->
        PickupPiece(
            serviceCode = serviceCode,
            quantity = pickupItem.quantity,
            destinationCountryCode = pickupItem.destinationCountryCode,
            containerCode = PICKUP_CONTAINER_CODE,
        )
    }
}

internal fun UpsRateResult?.toChargedPrice(): FaireMoney {
    val discountedPrice = this?.grandTotalOfAllIncentedCharge?.toDoubleOrNull()
    val nonDiscountedPrice = this?.grandTotalOfAllCharge?.toDoubleOrNull()
    val currencyCode = this?.currencyCode ?: "USD"

    val totalAmount = discountedPrice ?: nonDiscountedPrice ?: 0.00
    return moneyOf(Money.toCents(totalAmount), CurrencyUnit.of(currencyCode))
}

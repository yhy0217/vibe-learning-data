package com.faire.shipments.shipping_rates.data

import com.faire.core.protos.toUnit
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.shipping.api.BuyShipWithFaireShippingRateResponse.PurchasedParcel

internal fun ShippableParcel.toPurchasedParcel(
    signatureRequired: Boolean,
    weightUnit: MassUnit,
    distanceUnit: DistanceUnit,
): PurchasedParcel {
    val updatedParcel = if (parcel.predefinedPackageId == null) {
        parcel.copy(
            dimension = parcel.dimension!!.toUnit(distanceUnit),
            weight = parcel.weight!!.toUnit(weightUnit),
        )
    } else {
        parcel
    }
    return PurchasedParcel(
        parcel = updatedParcel,
        commercialInvoiceUrl = commercialInvoiceUrl,
        shippingLabelUrl = shippingLabelUrl,
        trackingCode = trackingCode,
        signatureRequired = signatureRequired,
        trackerUrl = easyPostTracker?.public_url,
    )
}

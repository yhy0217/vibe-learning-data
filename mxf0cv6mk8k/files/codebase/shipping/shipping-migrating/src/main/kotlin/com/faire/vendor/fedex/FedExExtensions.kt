package com.faire.vendor.fedex

import com.faire.api.ApiException.Companion.unprocessableEntity
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.fedex.Dimensions as FedExDimensions
import com.faire.proto.fedex.Weight as FedExWeight

fun String?.isGroundService(): Boolean {
    return this?.uppercase()?.contains("GROUND") == true
}

fun FedExDimensions.toFaireDimension(): Dimension {
    return Dimension(
        width = width?.toDouble(),
        length = length?.toDouble(),
        height = height?.toDouble(),
        unit = when (units) {
            "CM" -> DistanceUnit.CENTIMETERS
            "IN" -> DistanceUnit.INCHES
            else -> throw unprocessableEntity("Unexpected dimension unit: $units")
        },
    )
}

fun FedExWeight.toFaireWeight(): Weight {
    return Weight(
        weightValue = value_,
        weightUnit = when (unit) {
            "KG" -> MassUnit.KILOGRAMS
            "LB" -> MassUnit.POUNDS
            else -> throw unprocessableEntity("Unexpected mass unit: $unit")
        },
    )
}

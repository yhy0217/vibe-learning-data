package com.faire.vendor.ups

import com.faire.api.ApiException
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.ups.UpsTrackResponse

// Returns the EasyPost service string to be consistent with what we persist in the DbShipments table
fun UpsTrackResponse.TrackResponse.Shipment.Package.Service.toFaireService(): String? {
    return when (levelCode) {
        "01", "001" -> "NextDayAir"
        "02", "002" -> "2ndDayAir"
        "03", "003", "004" -> "Ground"
        "007" -> "Express"
        "008" -> "Expedited"
        "011", "20", "68" -> "UPSStandard"
        "012" -> "3DaySelect"
        "013" -> "NextDayAirSaver"
        "014" -> "NextDayAirEarlyAM"
        "059" -> "2ndDayAirAM"
        "065" -> "UPSSaver"
        "093" -> "SurePostOver1Lb"
        "094" -> "SurePostUnder1Lb"
        else -> null
    }
}

fun UpsTrackResponse.TrackResponse.Shipment.Package.Dimension.toFaireDimension(): Dimension {
    return Dimension(
        length = length,
        width = width,
        height = height,
        unit = when (unitOfDimension) {
            "CM" -> DistanceUnit.CENTIMETERS
            "IN" -> DistanceUnit.INCHES
            else -> throw ApiException.unprocessableEntity("Unexpected dimension unit: $unitOfDimension")
        },
    )
}

fun UpsTrackResponse.TrackResponse.Shipment.Package.Weight.toFaireWeight(): Weight {
    return Weight(
        weightValue = weight,
        weightUnit = when (unitOfMeasurement) {
            "KGS" -> MassUnit.KILOGRAMS
            "LBS" -> MassUnit.POUNDS
            "OZS" -> MassUnit.OUNCES
            else -> throw ApiException.unprocessableEntity("Unexpected mass unit: $unitOfMeasurement")
        },
    )
}

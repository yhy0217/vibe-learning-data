package com.faire.shipping.backfills.easypost_rates

import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import kotlin.math.cbrt
import kotlin.math.roundToInt

private const val MIN_ACCEPTABLE_WEIGHT_PREDICTION_LB = 0.25
private const val MIN_ACCEPTABLE_VOLUME_PREDICTION_CUBIC_INCHES = 144.0
private const val MAX_ACCEPTABLE_PARCEL_WEIGHT_LB = 149.99
private const val MIN_ACCEPTABLE_NUMBER_OF_PARCELS = 1

// Keep these guardrails and parcel calculations in sync with ModelEasyPostRatesRule.
internal object BoEasyPostRateParcelizer {
    fun toParcels(
        weightPredictionLb: Double,
        volumePredictionCubicInches: Double,
        numberOfParcelsPrediction: Double,
    ): List<Parcel> {
        val guardedWeightLb = maxOf(weightPredictionLb, MIN_ACCEPTABLE_WEIGHT_PREDICTION_LB)
        val guardedVolumeCubicInches =
            maxOf(volumePredictionCubicInches, MIN_ACCEPTABLE_VOLUME_PREDICTION_CUBIC_INCHES)
        val numberOfParcels = maxOf(numberOfParcelsPrediction.roundToInt(), MIN_ACCEPTABLE_NUMBER_OF_PARCELS)

        val weightPerParcelLb = minOf(guardedWeightLb / numberOfParcels, MAX_ACCEPTABLE_PARCEL_WEIGHT_LB)
        val dimensionPerParcelInches = cbrt(guardedVolumeCubicInches / numberOfParcels)

        return List(numberOfParcels) {
            Parcel(
                dimension = Dimension(
                    length = dimensionPerParcelInches,
                    width = dimensionPerParcelInches,
                    height = dimensionPerParcelInches,
                    unit = DistanceUnit.INCHES,
                ),
                weight = Weight(
                    weightValue = weightPerParcelLb,
                    weightUnit = MassUnit.POUNDS,
                ),
            )
        }
    }
}

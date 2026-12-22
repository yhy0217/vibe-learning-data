package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toImperial
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.Weight
import kotlin.math.abs

private val logger = Logger.getLogger(ProductArea.SHIPPING)

object CarrierMeasurementsHelper {
    fun checkHasNewMeasurements(
        newWeight: Weight,
        newDimension: Dimension?,
        existingWeight: Weight?,
        existingDimension: Dimension?,
        trackingCode: String?,
        shipmentToken: Token<SHIPMENT>,
    ): Boolean {
        if (existingDimension == null || existingWeight == null) return true

        return checkHasNewMeasurementsNormalized(
            newWeight = newWeight.toImperial(),
            newDimension = newDimension?.toImperial(),
            existingWeight = existingWeight.toImperial(),
            existingDimension = existingDimension.toImperial(),
            trackingCode = trackingCode,
            shipmentToken = shipmentToken,
        )
    }

    private fun checkHasNewMeasurementsNormalized(
        newWeight: Weight,
        newDimension: Dimension?,
        existingWeight: Weight,
        existingDimension: Dimension,
        trackingCode: String?,
        shipmentToken: Token<SHIPMENT>,
    ): Boolean {
        val hasNewWeight = hasNotableNewValue(existingWeight.weightValue, newWeight.weightValue)

        val hasNewDimension = (
            hasNotableNewValue(existingDimension.length, newDimension?.length)
                || hasNotableNewValue(existingDimension.width, newDimension?.width)
                || hasNotableNewValue(existingDimension.height, newDimension?.height)
            )

        if (hasNewWeight) {
            logger.info(
                message = "Existing weight $existingWeight " +
                    "mismatches latest weight $newWeight",
                metadata = mapOf(
                    "metadata" to mapOf(
                        "trackingCode" to (trackingCode ?: ""),
                        "shipmentToken" to shipmentToken,
                        "existingWeight" to existingWeight,
                        "newWeight" to newWeight,
                    ),
                ),
            )
        }
        if (hasNewDimension) {
            logger.info(
                message = "Existing dimensions $existingDimension " +
                    "mismatches latest dimensions $newDimension",
                metadata = mapOf(
                    "metadata" to mapOf(
                        "trackingCode" to (trackingCode ?: ""),
                        "shipmentToken" to shipmentToken,
                        "existingDimension" to existingDimension,
                        "newDimension" to newDimension,
                    ),
                ),
            )
        }

        return hasNewWeight || hasNewDimension
    }

    private fun hasNotableNewValue(existingValue: Double?, newValue: Double?): Boolean {
        return abs((existingValue ?: 0.0) - (newValue ?: 0.0)) > 0.01
    }
}

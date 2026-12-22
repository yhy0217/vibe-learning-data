package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TRACKING_CODE = "tracking_code"
private val SHIPMENT_TOKEN = Token.generate<SHIPMENT>()

private val WEIGHT = Weight(weightValue = 5.0, weightUnit = MassUnit.POUNDS)
private val DIMENSION = Dimension(length = 12.0, width = 8.0, height = 6.0, unit = DistanceUnit.INCHES)

@TagProductArea(ProductArea.SHIPPING)
internal class CarrierMeasurementsHelperTest {
    @Test
    fun `measurements are new when none are stored yet`() {
        assertThat(hasNewMeasurements(existingWeight = null, existingDimension = null)).isTrue()
    }

    @Test
    fun `measurements are new when only a weight is stored`() {
        assertThat(hasNewMeasurements(existingDimension = null)).isTrue()
    }

    @Test
    fun `identical measurements are not new`() {
        assertThat(hasNewMeasurements()).isFalse()
    }

    @Test
    fun `a weight change beyond the tolerance is new`() {
        assertThat(hasNewMeasurements(newWeight = WEIGHT.copy(weightValue = 5.5))).isTrue()
    }

    @Test
    fun `a dimension change beyond the tolerance is new`() {
        assertThat(hasNewMeasurements(newDimension = DIMENSION.copy(width = 9.0))).isTrue()
    }

    @Test
    fun `differences within the tolerance are not new`() {
        assertThat(
            hasNewMeasurements(
                newWeight = WEIGHT.copy(weightValue = 5.005),
                newDimension = DIMENSION.copy(width = 8.005),
            ),
        ).isFalse()
    }

    @Test
    fun `the same weight expressed in another unit is not new`() {
        assertThat(
            hasNewMeasurements(newWeight = Weight(weightValue = 2.26796, weightUnit = MassUnit.KILOGRAMS)),
        ).isFalse()
    }

    @Test
    fun `the same dimensions expressed in another unit are not new`() {
        assertThat(
            hasNewMeasurements(
                newDimension = Dimension(
                    length = 30.48,
                    width = 20.32,
                    height = 15.24,
                    unit = DistanceUnit.CENTIMETERS,
                ),
            ),
        ).isFalse()
    }

    private fun hasNewMeasurements(
        newWeight: Weight = WEIGHT,
        newDimension: Dimension? = DIMENSION,
        existingWeight: Weight? = WEIGHT,
        existingDimension: Dimension? = DIMENSION,
    ): Boolean = CarrierMeasurementsHelper.checkHasNewMeasurements(
        newWeight = newWeight,
        newDimension = newDimension,
        existingWeight = existingWeight,
        existingDimension = existingDimension,
        trackingCode = TRACKING_CODE,
        shipmentToken = SHIPMENT_TOKEN,
    )
}

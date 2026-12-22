package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.vendor.shipbob.models.ShipbobDimension
import com.faire.vendor.shipbob.models.ShipbobWeight
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobCaseMeasurementsMapperTest {

    @Test
    fun `maps warehouse-measured inches and pounds`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        assertThat(result).isEqualTo(
            Measurements(
                massUnit = MassUnit.POUNDS,
                weight = 2.5,
                distanceUnit = DistanceUnit.INCHES,
                length = 12.0,
                width = 9.0,
                height = 6.0,
            ),
        )
    }

    @Test
    fun `rounds values to four decimal places`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(
                length = 12.34567,
                width = 9.00004,
                height = 6.00005,
                unit = "inch",
                source = "ShipbobScan",
                isLocked = false,
            ),
            weight = ShipbobWeight(weight = 2.123456, unit = "lb"),
        )

        assertThat(result).isEqualTo(
            Measurements(
                massUnit = MassUnit.POUNDS,
                weight = 2.1235,
                distanceUnit = DistanceUnit.INCHES,
                length = 12.3457,
                width = 9.0,
                height = 6.0001,
            ),
        )
    }

    @Test
    fun `maps centimeters and kilograms`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 30.0, width = 20.0, height = 10.0, unit = "cm", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 1.5, unit = "kg"),
        )

        assertThat(result).isEqualTo(
            Measurements(
                massUnit = MassUnit.KILOGRAMS,
                weight = 1.5,
                distanceUnit = DistanceUnit.CENTIMETERS,
                length = 30.0,
                width = 20.0,
                height = 10.0,
            ),
        )
    }

    @Test
    fun `maps warehouse source regardless of casing`() {
        val lower = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "shipbobscan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )
        val upper = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "SHIPBOBSCAN", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        assertThat(lower).isNotNull()
        assertThat(upper).isEqualTo(lower)
    }

    @Test
    fun `maps ounces and grams`() {
        assertThat(ShipbobCaseMeasurementsMapper.mapMassUnit("oz")).isEqualTo(MassUnit.OUNCES)
        assertThat(ShipbobCaseMeasurementsMapper.mapMassUnit("g")).isEqualTo(MassUnit.GRAMS)
    }

    @Test
    fun `returns null for unknown distance unit`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "ft", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null for unknown mass unit`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "st"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null for non-positive dimension values`() {
        val zeroLength = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 0.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        val negativeWidth = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = -1.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        assertThat(zeroLength).isNull()
        assertThat(negativeWidth).isNull()
    }

    @Test
    fun `returns null for non-positive weight values`() {
        val zeroWeight = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 0.0, unit = "lb"),
        )

        val negativeWeight = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = -0.5, unit = "lb"),
        )

        assertThat(zeroWeight).isNull()
        assertThat(negativeWeight).isNull()
    }

    @Test
    fun `returns null for values at or above one million`() {
        val hugeLength = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 1_000_000.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        val hugeWeight = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2_500_000.0, unit = "lb"),
        )

        assertThat(hugeLength).isNull()
        assertThat(hugeWeight).isNull()
    }

    @Test
    fun `returns null for non-warehouse source`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "Brand", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null for user entry source`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "UserEntry", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "oz"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null for tester SKUs`() {
        val result = ShipbobCaseMeasurementsMapper.map(
            sku = "tester-option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when dimension or weight is missing`() {
        val missingDimension = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = null,
            weight = ShipbobWeight(weight = 2.5, unit = "lb"),
        )

        val missingWeight = ShipbobCaseMeasurementsMapper.map(
            sku = "option-token",
            dimension = ShipbobDimension(length = 12.0, width = 9.0, height = 6.0, unit = "inch", source = "ShipbobScan", isLocked = false),
            weight = null,
        )

        assertThat(missingDimension).isNull()
        assertThat(missingWeight).isNull()
    }

    @Test
    fun `returns null for missing units`() {
        assertThat(ShipbobCaseMeasurementsMapper.mapDistanceUnit(null)).isNull()
        assertThat(ShipbobCaseMeasurementsMapper.mapMassUnit(null)).isNull()
    }
}

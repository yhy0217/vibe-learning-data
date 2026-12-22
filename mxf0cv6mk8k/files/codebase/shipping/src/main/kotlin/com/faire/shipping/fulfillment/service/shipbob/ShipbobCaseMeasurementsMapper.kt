package com.faire.shipping.fulfillment.service.shipbob

import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipping.fulfillment.service.shipbob.ShipbobTesterNameResolver.TESTER_SKU_PREFIX
import com.faire.vendor.shipbob.models.ShipbobDimension
import com.faire.vendor.shipbob.models.ShipbobWeight
import java.math.BigDecimal
import java.math.RoundingMode

internal object ShipbobCaseMeasurementsMapper {
    private const val WAREHOUSE_SOURCE = "ShipbobScan"
    private const val MAX_VALUE = 1_000_000.0
    private const val CATALOG_DECIMAL_SCALE = 4

    fun map(
        sku: String?,
        dimension: ShipbobDimension?,
        weight: ShipbobWeight?,
    ): Measurements? {
        if (sku?.startsWith(TESTER_SKU_PREFIX) == true) return null
        if (dimension == null) return null
        if (!WAREHOUSE_SOURCE.equals(dimension.source, ignoreCase = true)) return null
        if (weight == null) return null
        val massUnit = mapMassUnit(weight.unit) ?: return null
        val weightValue = validValue(weight.weight) ?: return null
        val distanceUnit = mapDistanceUnit(dimension.unit) ?: return null
        val length = validValue(dimension.length) ?: return null
        val width = validValue(dimension.width) ?: return null
        val height = validValue(dimension.height) ?: return null
        return Measurements(
            massUnit = massUnit,
            weight = weightValue,
            distanceUnit = distanceUnit,
            length = length,
            width = width,
            height = height,
        )
    }

    fun mapDistanceUnit(unit: String?): DistanceUnit? = when (unit?.trim()?.lowercase()) {
        "in", "inch" -> DistanceUnit.INCHES
        "cm", "centimeter" -> DistanceUnit.CENTIMETERS
        else -> null
    }

    fun mapMassUnit(unit: String?): MassUnit? = when (unit?.trim()?.lowercase()) {
        "lb" -> MassUnit.POUNDS
        "oz" -> MassUnit.OUNCES
        "kg" -> MassUnit.KILOGRAMS
        "g" -> MassUnit.GRAMS
        else -> null
    }

    private fun validValue(value: Double?): Double? = value
        ?.let { BigDecimal.valueOf(it).setScale(CATALOG_DECIMAL_SCALE, RoundingMode.HALF_UP).toDouble() }
        ?.takeIf { it > 0 && it < MAX_VALUE }
}

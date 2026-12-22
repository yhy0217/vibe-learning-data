package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.ProductPhysicalMeasurementsConstraints.MAX_VALUE_EXCLUSIVE
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductOptionMeasurementTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `length, height and width are bounded properly`() {
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(length = MAX_VALUE_EXCLUSIVE))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(height = MAX_VALUE_EXCLUSIVE))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(width = MAX_VALUE_EXCLUSIVE))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(weight = MAX_VALUE_EXCLUSIVE))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(length = -1.0))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(height = -1.0))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(width = -1.0))
        assertBadRequestOutOfBoundMeasurements(generateMeasurements(weight = -1.0))
        assertProductWithCustomMeasurements(generateMeasurements(length = 0.0))
        assertProductWithCustomMeasurements(generateMeasurements(height = 0.0))
        assertProductWithCustomMeasurements(generateMeasurements(width = 0.0))
        assertProductWithCustomMeasurements(generateMeasurements(weight = 0.0))
    }

    private fun assertBadRequestOutOfBoundMeasurements(optionMeasurements: Measurements) {
        assertThatThrownBy {
            productBuilderProvider.get()
                .addProductOptionVariant(
                    variationName = "Size",
                    variationValue = "Huge",
                    setup = { measurements(optionMeasurements) },
                )
                .build(brand)
        }.isBadRequest()
    }

    private fun assertProductWithCustomMeasurements(optionMeasurements: Measurements) {
        val customMeasurementProduct = productBuilderProvider.get()
            .addProductOptionVariant(
                variationName = "Size",
                variationValue = "Huge",
                setup = { measurements(optionMeasurements) },
            )
            .build(brand)

        assertThat(customMeasurementProduct.options[0].measurements).isEqualTo(optionMeasurements)
    }

    private fun generateMeasurements(
        weight: Double? = 1.0,
        height: Double? = 2.0,
        length: Double? = 3.0,
        width: Double? = 4.0,
        massUnit: MassUnit? = MassUnit.POUNDS,
        distanceUnit: DistanceUnit? = DistanceUnit.INCHES,
    ): Measurements = Measurements(
        massUnit = massUnit,
        weight = weight,
        distanceUnit = distanceUnit,
        height = height,
        length = length,
        width = width,
    )
}

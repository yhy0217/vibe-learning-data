package com.faire.catalogs.product_attribute_coverage

import com.faire.address.Country
import com.faire.brand.createBrandFairePlusDetails
import com.faire.brand.updateBrandFairePlusDetails
import com.faire.brands.BrandEvent
import com.faire.core.event.ServiceEventFixture
import com.faire.product.ProductBuilder
import com.faire.proto.data.FairePlusCoiStatus
import com.faire.proto.data.FairePlusTosStatus
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.google.inject.Provider
import jakarta.inject.Inject

private const val VALID_GTIN = "00614141453245"

class ProductAttributeCoverageTestUtil @Inject internal constructor(
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun replicateFairePlusDetails(brand: BrandEvent) {
        serviceEventFixture.createBrandFairePlusDetails(
            brandToken = brand.token,
            isMarkedFairePlusInSalesforce = true,
            tosStatus = FairePlusTosStatus.TOS_ACCEPTED,
            coiStatus = FairePlusCoiStatus.COI_APPROVED,
        )
    }

    fun markBrandNotFairePlus(brand: BrandEvent) {
        serviceEventFixture.updateBrandFairePlusDetails(brand.token) { event ->
            event.copy(isMarkedFairePlusInSalesforce = false)
        }
    }

    fun createOptionsWithMissingGtin(brand: BrandEvent, count: Int) {
        createProductWithOptions(brand = brand, count = count, gtin = null, madeInCountry = null, measurements = null)
    }

    fun createOptionsWithGtinButMissingKeyAttributes(brand: BrandEvent, count: Int) {
        createProductWithOptions(brand = brand, count = count, gtin = VALID_GTIN, madeInCountry = null, measurements = null)
    }

    fun createOptionsWithAllAttributes(brand: BrandEvent, count: Int) {
        createProductWithOptions(
            brand = brand,
            count = count,
            gtin = VALID_GTIN,
            madeInCountry = Country.USA,
            measurements = Measurements(
                weight = 1.0,
                massUnit = MassUnit.POUNDS,
                length = 1.0,
                width = 1.0,
                height = 1.0,
                distanceUnit = DistanceUnit.INCHES,
            ),
        )
    }

    private fun createProductWithOptions(
        brand: BrandEvent,
        count: Int,
        gtin: String?,
        madeInCountry: Country?,
        measurements: Measurements?,
    ) {
        val builder = productBuilderProvider.get().setMadeInCountry(madeInCountry)
        repeat(count) { index ->
            builder.addProductOption(
                productVariants = listOf(ProductVariation("Size", "Size $index")),
                gtin = gtin,
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                measurements(measurements)
            }
        }
        builder.build(brand)
    }
}

package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.BrandShippingPackageQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingPackageEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs
    fun `upserting brand shipping package`() {
        val brandEvent = testSetupHelper.createBrand()
        testSetupHelper.createBrandShippingPackage(
            brandToken = brandEvent.token,
            containerMeasurements = Measurements(
                massUnit = MassUnit.GRAMS,
                weight = 150.0,
                distanceUnit = DistanceUnit.CENTIMETERS,
                length = 15.0,
                width = 5.0,
                height = 3.0,
            ),
            packagingWeight = Weight(weightUnit = MassUnit.GRAMS, weightValue = 500.0),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandShippingPackage = BrandShippingPackageQueries.getPackagesForBrands(session, listOf(brandEvent.token))
                .getValue(brandEvent.token)
                .single()

            with(dbBrandShippingPackage) {
                assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
                assertThat(containerWeight).isEqualTo(150.0)
                assertThat(distanceUnit).isEqualTo(DistanceUnit.CENTIMETERS)
                assertThat(length).isEqualTo(15.0)
                assertThat(width).isEqualTo(5.0)
                assertThat(height).isEqualTo(3.0)
                assertThat(packagingWeight).isEqualTo(500.0)
                assertThat(isDefault).isTrue()
                assertThat(deletedAt).isNull()
            }
        }
    }
}

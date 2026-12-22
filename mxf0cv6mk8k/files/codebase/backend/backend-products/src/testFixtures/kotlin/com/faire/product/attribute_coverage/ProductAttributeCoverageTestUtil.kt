package com.faire.product.attribute_coverage

import com.faire.address.Country
import com.faire.brand.faire_plus.BrandFairePlusDetailsQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.FairePlusCoiStatus
import com.faire.proto.data.FairePlusOnboardingEntryPoint
import com.faire.proto.data.FairePlusTosStatus
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.test.TestFixtures
import jakarta.inject.Inject

internal class ProductAttributeCoverageTestUtil @Inject internal constructor(
    private val testFixtures: TestFixtures,
    private val clock: Clock,
) {

    fun createProductsWithMissingGtin(count: Int, brand: Brand) {
        repeat(count) { index ->
            testFixtures.createProduct(
                brand = brand,
                name = "Product without GTIN $index",
                gtin = null,
                brandCode = "BC-$index",
            )
        }
    }

    fun createProductsWithGtin(count: Int, brand: Brand) {
        repeat(count) { index ->
            testFixtures.createProduct(
                brand = brand,
                name = "Product with GTIN $index",
                gtin = "00614141453245",
                brandCode = "BC-$index",
            )
        }
    }

    fun createProductsWithGtinButMissingKeyAttributes(count: Int, brand: Brand) {
        repeat(count) { index ->
            testFixtures.createProduct(
                brand = brand,
                name = "Product with GTIN but missing key attributes $index",
                gtin = "00614141453245",
                measurements = null,
                madeInCountry = null,
            )
        }
    }

    fun createProductsWithAllAttributes(count: Int, brand: Brand) {
        repeat(count) { index ->
            testFixtures.createProduct(
                brand = brand,
                name = "Product with all key attributes $index",
                gtin = "00614141453245",
                measurements = Measurements(
                    weight = 1.0,
                    massUnit = MassUnit.POUNDS,
                    length = 1.0,
                    width = 1.0,
                    height = 1.0,
                    distanceUnit = DistanceUnit.INCHES,
                ),
                madeInCountry = Country.USA,
            )
        }
    }

    fun setValidDefaultBrandFairePlusDetails(session: WriteSession, brandToken: Token<TokenType.BRAND>) {
        val details = BrandFairePlusDetailsQueries.singleByBrandToken(session, brandToken)!!
        details.onboardingEntryPoint = FairePlusOnboardingEntryPoint.MANUAL
        details.onboardingStartedAt = clock.currentDateTime()
        details.firstBecameFairePlusAt = clock.currentDateTime()
        details.tosStatus = FairePlusTosStatus.TOS_ACCEPTED
        details.tosLastAcceptedAt = clock.currentDateTime()
        details.coiStatus = FairePlusCoiStatus.COI_APPROVED
        details.coiLastUploadedAt = clock.currentDateTime()
        details.coiLastApprovedAt = clock.currentDateTime()
        details.coiExpiresAt = null
        details.zendeskTicketId = null
        session.update(details)
    }
}

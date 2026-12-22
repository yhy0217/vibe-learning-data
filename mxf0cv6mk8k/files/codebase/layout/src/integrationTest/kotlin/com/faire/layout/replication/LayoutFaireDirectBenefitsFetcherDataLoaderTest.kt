package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_DIRECT)
internal class LayoutFaireDirectBenefitsFetcherDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataLoader: FaireDirectBenefitsFetcher.DataLoader

    @Test
    fun `getElevateSignupDiscounts returns the requested brands' discounts for the retailer`() {
        val retailer = Token.generate<RETAILER>()
        val brand = Token.generate<BRAND>()
        val otherBrand = Token.generate<BRAND>()
        val freeShippingUntil = DateTime("2026-01-01")
        val expiresAt = DateTime("2026-02-01")

        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailer,
            brandToken = brand,
            amount = moneyOf(5_00, "USD"),
            expiresAt = expiresAt,
            freeShippingUntil = freeShippingUntil,
        )
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailer,
            brandToken = otherBrand,
            amount = moneyOf(3_00, "USD"),
            expiresAt = null,
        )

        val result = dataLoader.getElevateSignupDiscounts(setOf(brand), retailer)

        assertThat(result.keys).containsExactly(brand)
        with(result.getValue(brand)) {
            assertThat(brandToken).isEqualTo(brand.id)
            assertThat(retailerToken).isEqualTo(retailer.id)
            assertThat(freeShippingUntilDate).isEqualTo(freeShippingUntil.millis)
            assertThat(creditExpiresAtDate).isEqualTo(expiresAt.millis)
            assertThat(creditClaimedAtDate).isNull()
        }
    }

    @Test
    fun `getElevateSignupDiscounts excludes discounts for a different retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(5_00, "USD"),
            expiresAt = null,
        )

        val result = dataLoader.getElevateSignupDiscounts(setOf(brandToken), Token.generate())

        assertThat(result).isEmpty()
    }

    @Test
    fun `getElevateSignupDiscounts returns empty for an empty brand set`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            amount = moneyOf(5_00, "USD"),
            expiresAt = null,
        )

        assertThat(dataLoader.getElevateSignupDiscounts(setOf(), retailerToken)).isEmpty()
    }
}

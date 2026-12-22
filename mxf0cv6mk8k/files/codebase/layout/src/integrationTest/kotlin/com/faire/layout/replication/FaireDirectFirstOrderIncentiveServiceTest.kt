package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.direct.FaireDirectFirstOrderIncentiveService
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BrandDiscount
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_DIRECT)
internal class FaireDirectFirstOrderIncentiveServiceTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var service: FaireDirectFirstOrderIncentiveService

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var now: DateTime

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        brandToken = Token.generate()
        now = clock.currentDateTime()
    }

    @Test
    fun `returns the percentage and the cap for a percentage discount on the replica`() {
        testSetupHelper.createRetailer(token = retailerToken)
        createPercentageDiscount(amountBps = 1500L, maxAmountCents = 250_00L)

        val incentive = service.getFirstOrderIncentive(retailerToken, brandToken)!!

        with(incentive) {
            assertThat(amountBps).isEqualTo(1500L)
            assertThat(maxPercentageDiscountAmount).isEqualTo(moneyOf(250_00, USD))
        }
    }

    @Test
    fun `labels the cap with the retailer's current currency rather than the discount row's currency`() {
        testSetupHelper.createRetailer(token = retailerToken, currencyUnit = CAD)
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(0, USD),
            expiresAt = null,
            amountBps = 1500L,
            maxAmountCents = 250_00L,
        )

        val incentive = service.getFirstOrderIncentive(retailerToken, brandToken)!!

        assertThat(incentive.maxPercentageDiscountAmount).isEqualTo(moneyOf(250_00, CAD))
    }

    @Test
    fun `returns null when the retailer is missing from the replica`() {
        createPercentageDiscount(amountBps = 1500L, maxAmountCents = 250_00L)

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `returns null when the retailer has no discount for the brand`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            amount = moneyOf(0, USD),
            expiresAt = null,
            amountBps = 1500L,
            maxAmountCents = 250_00L,
        )

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `returns null when the discount belongs to a different retailer`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = Token.generate(),
            brandToken = brandToken,
            amount = moneyOf(0, USD),
            expiresAt = null,
            amountBps = 1500L,
            maxAmountCents = 250_00L,
        )

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `returns null for a fixed-amount discount`() {
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(100_00, USD),
            expiresAt = null,
        )

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `returns null when the discount has expired unclaimed`() {
        testSetupHelper.createRetailer(token = retailerToken)
        createPercentageDiscount(amountBps = 1500L, maxAmountCents = 250_00L, expiresAt = now.minusDays(1))

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `returns null when the retailer already used a Faire Direct percentage discount with the brand`() {
        testSetupHelper.createRetailer(token = retailerToken)
        createPercentageDiscount(amountBps = 1500L, maxAmountCents = 250_00L)
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500L,
                ),
            ),
        )

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)).isNull()
    }

    @Test
    fun `returns the incentive when a used discount still carries free shipping`() {
        testSetupHelper.createRetailer(token = retailerToken)
        createPercentageDiscount(
            amountBps = 1500L,
            maxAmountCents = 250_00L,
            freeShippingUntil = now.plusDays(1),
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500L,
                ),
            ),
        )

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)!!.amountBps).isEqualTo(1500L)
    }

    @Test
    fun `returns the incentive when the used discount belongs to a different brand`() {
        testSetupHelper.createRetailer(token = retailerToken)
        createPercentageDiscount(amountBps = 1500L, maxAmountCents = 250_00L)
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500L,
                ),
            ),
        )

        assertThat(service.getFirstOrderIncentive(retailerToken, brandToken)!!.amountBps).isEqualTo(1500L)
    }

    private fun createPercentageDiscount(
        amountBps: Long,
        maxAmountCents: Long?,
        expiresAt: DateTime? = null,
        freeShippingUntil: DateTime? = null,
    ) {
        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(0, USD),
            expiresAt = expiresAt,
            freeShippingUntil = freeShippingUntil,
            amountBps = amountBps,
            maxAmountCents = maxAmountCents,
        )
    }
}

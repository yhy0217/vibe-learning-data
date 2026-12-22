package com.faire.brand_page

import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.brand.seams.BrandPageRemainingCreditBalance
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageBrandSpecificCreditBalanceFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutBrandPageBrandSpecificCreditBalanceFetcher

    @Inject
    private lateinit var boundFetcher: BrandPageBrandSpecificCreditBalanceFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `the seam binding resolves to the Layout implementation`() {
        assertThat(boundFetcher).isInstanceOf(LayoutBrandPageBrandSpecificCreditBalanceFetcher::class.java)
    }

    @Test
    fun `returns nothing when the retailer has no credit for the brand`() {
        assertThat(balances()).isEmpty()
    }

    @Test
    fun `returns the whole amount of an unused credit`() {
        val expiresAt = clock.currentDateTime().plusDays(30)
        val credit = createCredit(amountMinor = 1_000, expiresAt = expiresAt)

        assertThat(balances()).containsExactly(
            BrandPageRemainingCreditBalance(
                creditToken = credit.token.id,
                remainingCreditBalance = moneyOf(1_000, USD),
                remainingCreditExpirationDate = expiresAt.millis,
                creditType = BrandSpecificCreditType.VOLUME_PRICING,
            ),
        )
    }

    @Test
    fun `returns the unredeemed part of a partially redeemed credit`() {
        val credit = createCredit(amountMinor = 1_000)
        redeem(credit.token, amountMinor = 250)
        redeem(credit.token, amountMinor = 100)

        assertThat(balances().map { it.remainingCreditBalance }).containsExactly(moneyOf(650, USD))
    }

    @Test
    fun `keeps a fully redeemed credit with a zero balance`() {
        val credit = createCredit(amountMinor = 1_000)
        redeem(credit.token, amountMinor = 1_000)

        assertThat(balances().map { it.creditToken to it.remainingCreditBalance })
            .containsExactly(credit.token.id to moneyOf(0, USD))
    }

    @Test
    fun `keeps an over redeemed credit with a negative balance`() {
        val credit = createCredit(amountMinor = 1_000)
        redeem(credit.token, amountMinor = 1_200)

        assertThat(balances().map { it.remainingCreditBalance }).containsExactly(moneyOf(-200, USD))
    }

    @Test
    fun `ignores redemptions of other credits and discounts of other types`() {
        val credit = createCredit(amountMinor = 1_000)
        redeem(Token.generate(), amountMinor = 400)
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(300, USD),
                    appliedBrandSpecificCreditToken = credit.token,
                ),
            ),
        )

        assertThat(balances().map { it.remainingCreditBalance }).containsExactly(moneyOf(1_000, USD))
    }

    @Test
    fun `counts the amount of child credits as used when the parent credit has applied discounts`() {
        val parent = createCredit(amountMinor = 1_000, expiresAt = clock.currentDateTime().plusDays(10))
        val child = createCredit(
            amountMinor = 300,
            parentCreditToken = parent.token,
            expiresAt = clock.currentDateTime().plusDays(20),
        )
        redeem(parent.token, amountMinor = 100)

        assertThat(balances().map { it.creditToken to it.remainingCreditBalance }).containsExactly(
            parent.token.id to moneyOf(600, USD),
            child.token.id to moneyOf(300, USD),
        )
    }

    @Test
    fun `does not count child credits when the parent credit has no applied discounts`() {
        val parent = createCredit(amountMinor = 1_000, expiresAt = clock.currentDateTime().plusDays(10))
        val child = createCredit(
            amountMinor = 300,
            parentCreditToken = parent.token,
            expiresAt = clock.currentDateTime().plusDays(20),
        )

        assertThat(balances().map { it.creditToken to it.remainingCreditBalance }).containsExactly(
            parent.token.id to moneyOf(1_000, USD),
            child.token.id to moneyOf(300, USD),
        )
    }

    @Test
    fun `excludes expired credits`() {
        createCredit(amountMinor = 1_000, expiresAt = clock.currentDateTime().minusDays(1))
        val active = createCredit(amountMinor = 500, expiresAt = clock.currentDateTime().plusDays(1))

        assertThat(balances().map { it.creditToken }).containsExactly(active.token.id)
    }

    @Test
    fun `excludes a credit that expires exactly now and includes one that expires a second later`() {
        createCredit(amountMinor = 1_000, expiresAt = clock.currentDateTime())
        val justActive = createCredit(amountMinor = 500, expiresAt = clock.currentDateTime().plusSeconds(1))

        assertThat(balances().map { it.creditToken }).containsExactly(justActive.token.id)
    }

    @Test
    fun `returns every credit type when no type is given`() {
        val volumePricing = createCredit(type = BrandSpecificCreditType.VOLUME_PRICING)
        val exclusivity = createCredit(type = BrandSpecificCreditType.EXCLUSIVITY)

        assertThat(balances(type = null).map { it.creditToken })
            .containsExactlyInAnyOrder(volumePricing.token.id, exclusivity.token.id)
    }

    @Test
    fun `filters to volume pricing credits`() {
        val volumePricing = createCredit(type = BrandSpecificCreditType.VOLUME_PRICING)
        createCredit(type = BrandSpecificCreditType.EXCLUSIVITY)

        assertThat(balances(type = BrandSpecificCreditType.VOLUME_PRICING).map { it.creditToken })
            .containsExactly(volumePricing.token.id)
    }

    @Test
    fun `filters to exclusivity credits`() {
        createCredit(type = BrandSpecificCreditType.VOLUME_PRICING)
        val exclusivity = createCredit(type = BrandSpecificCreditType.EXCLUSIVITY)

        assertThat(balances(type = BrandSpecificCreditType.EXCLUSIVITY).map { it.creditToken })
            .containsExactly(exclusivity.token.id)
    }

    @Test
    fun `does not return credits of another retailer or brand`() {
        val credit = createCredit()
        testSetupHelper.createBrandSpecificCredit(retailerToken = Token.generate(), brandToken = brandToken)
        testSetupHelper.createBrandSpecificCredit(retailerToken = retailerToken, brandToken = Token.generate())

        assertThat(balances().map { it.creditToken }).containsExactly(credit.token.id)
    }

    @Test
    fun `orders credits by expiry regardless of creation order`() {
        val latest = createCredit(expiresAt = clock.currentDateTime().plusDays(30))
        val earliest = createCredit(expiresAt = clock.currentDateTime().plusDays(5))
        val middle = createCredit(expiresAt = clock.currentDateTime().plusDays(15))

        assertThat(balances().map { it.creditToken })
            .containsExactly(earliest.token.id, middle.token.id, latest.token.id)
    }

    @Test
    fun `returns the balance in the retailer currency`() {
        val credit = createCredit(amountMinor = 1_000, retailerCurrency = CAD)
        redeem(credit.token, amountMinor = 400, retailerCurrency = CAD)

        assertThat(balances().map { it.remainingCreditBalance }).containsExactly(moneyOf(600, CAD))
    }

    @Test
    fun `returns the soonest expiring volume pricing credit as the remaining volume pricing credit`() {
        createCredit(type = BrandSpecificCreditType.EXCLUSIVITY, expiresAt = clock.currentDateTime().plusDays(1))
        createCredit(expiresAt = clock.currentDateTime().plusDays(30))
        val soonest = createCredit(amountMinor = 500, expiresAt = clock.currentDateTime().plusDays(5))
        redeem(soonest.token, amountMinor = 200)

        val remaining = fetcher.getRemainingVolumePricingCredit(retailerToken, brandToken)

        assertThat(remaining?.creditToken).isEqualTo(soonest.token.id)
        assertThat(remaining?.remainingCreditBalance).isEqualTo(moneyOf(300, USD))
    }

    @Test
    fun `returns no remaining volume pricing credit when the retailer has none`() {
        createCredit(type = BrandSpecificCreditType.EXCLUSIVITY)

        assertThat(fetcher.getRemainingVolumePricingCredit(retailerToken, brandToken)).isNull()
    }

    private fun balances(type: BrandSpecificCreditType? = null): List<BrandPageRemainingCreditBalance> {
        return fetcher.getNonExpiredCreditBalances(retailerToken, brandToken, type)
    }

    private fun createCredit(
        amountMinor: Long = 1_000,
        type: BrandSpecificCreditType = BrandSpecificCreditType.VOLUME_PRICING,
        retailerCurrency: CurrencyUnit = USD,
        parentCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null,
        expiresAt: DateTime = clock.currentDateTime().plusDays(30),
    ): BrandSpecificCreditEvent = testSetupHelper.createBrandSpecificCredit(
        retailerToken = retailerToken,
        brandToken = brandToken,
        type = type,
        amountMinor = amountMinor,
        retailerCurrency = retailerCurrency,
        parentCreditToken = parentCreditToken,
        expiresAt = expiresAt,
    )

    private fun redeem(
        creditToken: Token<BRAND_SPECIFIC_CREDIT>,
        amountMinor: Long,
        retailerCurrency: CurrencyUnit = USD,
    ) {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            retailerCurrency = retailerCurrency,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
                    retailerAmount = moneyOf(amountMinor, retailerCurrency),
                    appliedBrandSpecificCreditToken = creditToken,
                ),
            ),
        )
    }
}

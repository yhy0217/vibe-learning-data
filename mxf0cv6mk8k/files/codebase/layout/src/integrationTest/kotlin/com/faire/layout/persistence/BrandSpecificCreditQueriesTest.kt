package com.faire.layout.persistence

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
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandSpecificCreditQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `findNonExpiredByRetailerAndBrand uses a strict expiry cutoff`() {
        val now = clock.currentDateTime()
        testSetupHelper.createBrandSpecificCredit(retailerToken = retailerToken, brandToken = brandToken, expiresAt = now)
        val active = testSetupHelper.createBrandSpecificCredit(
            retailerToken = retailerToken,
            brandToken = brandToken,
            expiresAt = now.plusSeconds(1),
        )

        assertThat(findNonExpiredTokens(type = null)).containsExactly(active.token)
    }

    @Test
    fun `findNonExpiredByRetailerAndBrand filters by type only when one is given`() {
        val volumePricing = testSetupHelper.createBrandSpecificCredit(
            retailerToken = retailerToken,
            brandToken = brandToken,
            type = BrandSpecificCreditType.VOLUME_PRICING,
        )
        val exclusivity = testSetupHelper.createBrandSpecificCredit(
            retailerToken = retailerToken,
            brandToken = brandToken,
            type = BrandSpecificCreditType.EXCLUSIVITY,
        )

        assertThat(findNonExpiredTokens(type = null))
            .containsExactlyInAnyOrder(volumePricing.token, exclusivity.token)
        assertThat(findNonExpiredTokens(type = BrandSpecificCreditType.VOLUME_PRICING))
            .containsExactly(volumePricing.token)
        assertThat(findNonExpiredTokens(type = BrandSpecificCreditType.EXCLUSIVITY))
            .containsExactly(exclusivity.token)
    }

    @Test
    fun `findNonExpiredByRetailerAndBrand scopes to the retailer and brand`() {
        val credit = testSetupHelper.createBrandSpecificCredit(retailerToken = retailerToken, brandToken = brandToken)
        testSetupHelper.createBrandSpecificCredit(retailerToken = Token.generate(), brandToken = brandToken)
        testSetupHelper.createBrandSpecificCredit(retailerToken = retailerToken, brandToken = Token.generate())

        assertThat(findNonExpiredTokens(type = null)).containsExactly(credit.token)
    }

    @Test
    fun `getUnusedAmounts is empty without credits`() {
        val unusedAmounts = transactor.callReplicaReadOnly { session ->
            BrandSpecificCreditQueries.getUnusedAmounts(session = session, credits = listOf())
        }

        assertThat(unusedAmounts).isEmpty()
    }

    @Test
    fun `getUnusedAmounts subtracts applied discounts and child credits`() {
        val parent = createCredit(amountMinor = 1_000)
        val untouched = createCredit(amountMinor = 500)
        createCredit(amountMinor = 300, parentCreditToken = parent.token)
        redeem(parent.token, amountMinor = 100)
        redeem(parent.token, amountMinor = 50)

        assertThat(getUnusedAmounts(parent.token, untouched.token)).isEqualTo(
            mapOf(
                parent.token to 550L,
                untouched.token to 500L,
            ),
        )
    }

    @Test
    fun `getUnusedAmounts ignores child credits of a credit with no applied discounts`() {
        val parent = createCredit(amountMinor = 1_000)
        createCredit(amountMinor = 300, parentCreditToken = parent.token)

        assertThat(getUnusedAmounts(parent.token)).isEqualTo(mapOf(parent.token to 1_000L))
    }

    private fun findNonExpiredTokens(type: BrandSpecificCreditType?): List<Token<BRAND_SPECIFIC_CREDIT>> {
        return transactor.callReplicaReadOnly { session ->
            BrandSpecificCreditQueries.findNonExpiredByRetailerAndBrand(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
                type = type,
                now = clock.currentDateTime(),
            ).map { it.token }
        }
    }

    private fun getUnusedAmounts(vararg creditTokens: Token<BRAND_SPECIFIC_CREDIT>): Map<Token<BRAND_SPECIFIC_CREDIT>, Long> {
        return transactor.callReplicaReadOnly { session ->
            val credits = BrandSpecificCreditQueries.findNonExpiredByRetailerAndBrand(
                session = session,
                retailerToken = retailerToken,
                brandToken = brandToken,
                type = null,
                now = clock.currentDateTime(),
            ).filter { it.token in creditTokens }
            BrandSpecificCreditQueries.getUnusedAmounts(session = session, credits = credits)
        }
    }

    private fun createCredit(
        amountMinor: Long,
        parentCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null,
    ): BrandSpecificCreditEvent =
        testSetupHelper.createBrandSpecificCredit(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amountMinor = amountMinor,
            parentCreditToken = parentCreditToken,
        )

    private fun redeem(creditToken: Token<BRAND_SPECIFIC_CREDIT>, amountMinor: Long) {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
                    retailerAmount = moneyOf(amountMinor, USD),
                    appliedBrandSpecificCreditToken = creditToken,
                ),
            ),
        )
    }
}

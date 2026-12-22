package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.BrandSpecificCreditQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandSpecificCredit
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class BrandSpecificCreditConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `publish create and update events`() {
        val expectedExclusivityAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedBrandToken = Token.generate<BRAND>()
        val expectedExpiresAt = clock.currentDateTime().plusDays(30)

        val brandSpecificCredit = testSetupHelper.createBrandSpecificCredit(
            exclusivityAgreementToken = expectedExclusivityAgreementToken,
            retailerToken = expectedRetailerToken,
            brandToken = expectedBrandToken,
            type = BrandSpecificCredit.BrandSpecificCreditType.EXCLUSIVITY,
            amountMinor = 1_000L,
            retailerCurrency = CurrencyUnit.USD,
            expiresAt = expectedExpiresAt,
            payoutState = BrandSpecificCredit.PayoutState.SHOULD_PAYOUT,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandSpecificCredit = BrandSpecificCreditQueries.findByToken(session, brandSpecificCredit.token)
            with(dbBrandSpecificCredit) {
                assertThat(exclusivityAgreementToken).isEqualTo(expectedExclusivityAgreementToken)
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(brandToken).isEqualTo(expectedBrandToken)
                assertThat(type).isEqualTo(BrandSpecificCredit.BrandSpecificCreditType.EXCLUSIVITY)
                assertThat(amountMinor).isEqualTo(1_000L)
                assertThat(retailerCurrency).isEqualTo(CurrencyUnit.USD)
                assertThat(expiresAt).isEqualTo(expectedExpiresAt)
                assertThat(payoutState).isEqualTo(BrandSpecificCredit.PayoutState.SHOULD_PAYOUT)
                assertThat(amount).isEqualTo(moneyOf(1_000L, CurrencyUnit.USD))
            }

            val nonExpiredCredits = BrandSpecificCreditQueries.findNonExpiredWithExclusivityAgreementForBrands(
                session = session,
                brandTokens = setOf(expectedBrandToken),
                now = clock.currentDateTime(),
            )
            assertThat(nonExpiredCredits.map { it.token }).containsExactly(brandSpecificCredit.token)
        }

        testSetupHelper.updateBrandSpecificCredit(brandSpecificCredit.token) { event ->
            event.copy(
                amount = moneyOf(2_000L, CurrencyUnit.USD),
                payoutState = BrandSpecificCredit.PayoutState.PAID,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrandSpecificCredit = BrandSpecificCreditQueries.findByToken(session, brandSpecificCredit.token)
            with(dbBrandSpecificCredit) {
                assertThat(amountMinor).isEqualTo(2_000L)
                assertThat(payoutState).isEqualTo(BrandSpecificCredit.PayoutState.PAID)
            }
        }
    }

    @Test
    fun `findNonExpiredWithExclusivityAgreementForBrands excludes expired and non-exclusivity credits`() {
        val brandToken = Token.generate<BRAND>()

        val nonExpiredWithAgreement = testSetupHelper.createBrandSpecificCredit(
            brandToken = brandToken,
            exclusivityAgreementToken = Token.generate(),
            expiresAt = clock.currentDateTime().plusDays(30),
        )
        testSetupHelper.createBrandSpecificCredit(
            brandToken = brandToken,
            exclusivityAgreementToken = null,
            expiresAt = clock.currentDateTime().plusDays(30),
        )
        testSetupHelper.createBrandSpecificCredit(
            brandToken = brandToken,
            exclusivityAgreementToken = Token.generate(),
            expiresAt = clock.currentDateTime().minusDays(1),
        )

        transactor.callReplicaReadOnly { session ->
            val nonExpiredCredits = BrandSpecificCreditQueries.findNonExpiredWithExclusivityAgreementForBrands(
                session = session,
                brandTokens = setOf(brandToken),
                now = clock.currentDateTime(),
            )
            assertThat(nonExpiredCredits.map { it.token }).containsExactly(nonExpiredWithAgreement.token)
        }
    }
}

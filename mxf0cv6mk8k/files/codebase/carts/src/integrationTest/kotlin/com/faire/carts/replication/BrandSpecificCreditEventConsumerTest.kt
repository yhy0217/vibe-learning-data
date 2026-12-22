package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandSpecificCredit
import com.faire.carts.persistence.DbBrandSpecificCreditTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandSpecificCredit
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.ORDERS)
internal class BrandSpecificCreditEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upserting brand specific credit creates and updates the entity`() {
        val brandSpecificCreditToken = Token.generate<BRAND_SPECIFIC_CREDIT>()
        val exclusivityAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandSpecificCredit(
            token = brandSpecificCreditToken,
            exclusivityAgreementToken = exclusivityAgreementToken,
            retailerToken = retailerToken,
            brandToken = brandToken,
            type = BrandSpecificCredit.BrandSpecificCreditType.VOLUME_PRICING,
            amountMinor = 1_000L,
            retailerCurrency = CurrencyUnit.USD,
            payoutState = BrandSpecificCredit.PayoutState.SHOULD_PAYOUT,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandSpecificCredit = findByToken(session, brandSpecificCreditToken)
            with(dbBrandSpecificCredit) {
                assertThat(token).isEqualTo(brandSpecificCreditToken)
                assertThat(this.exclusivityAgreementToken).isEqualTo(exclusivityAgreementToken)
                assertThat(this.retailerToken).isEqualTo(retailerToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.type).isEqualTo(BrandSpecificCredit.BrandSpecificCreditType.VOLUME_PRICING)
                assertThat(amountMinor).isEqualTo(1_000L)
                assertThat(retailerCurrency).isEqualTo(CurrencyUnit.USD)
                assertThat(payoutState).isEqualTo(BrandSpecificCredit.PayoutState.SHOULD_PAYOUT)
                assertThat(amount).isEqualTo(moneyOf(1_000L, CurrencyUnit.USD))
            }
        }

        testSetupHelper.updateBrandSpecificCredit(brandSpecificCreditToken) { brandSpecificCreditEvent ->
            brandSpecificCreditEvent.copy(
                amount = moneyOf(2_000L, CurrencyUnit.USD),
                payoutState = BrandSpecificCredit.PayoutState.PAID,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrandSpecificCredit = findByToken(session, brandSpecificCreditToken)
            with(dbBrandSpecificCredit) {
                assertThat(amountMinor).isEqualTo(2_000L)
                assertThat(payoutState).isEqualTo(BrandSpecificCredit.PayoutState.PAID)
            }
        }
    }

    private fun findByToken(
        session: ReadSession,
        brandSpecificCreditToken: Token<BRAND_SPECIFIC_CREDIT>,
    ): DbBrandSpecificCredit {
        return session.createYawnCriteria(DbBrandSpecificCreditTable) { brandSpecificCredits ->
            addEq(brandSpecificCredits.token, brandSpecificCreditToken)
        }.uniqueResult()!!
    }
}

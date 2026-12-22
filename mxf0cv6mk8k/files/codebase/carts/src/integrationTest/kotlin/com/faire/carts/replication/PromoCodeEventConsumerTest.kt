package com.faire.carts.replication

import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbPromoCodeTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.promotions.PromoCodeData
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PromoCodeEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates a promo code`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val event = testSetupHelper.createPromoCode(
            code = "TESTCODE10",
            type = PromoCodeData.Type.BRAND_PROMO_CODE,
            brandToken = brandToken,
            discountPercentage = 10L,
            minimumOrderAmountCents = 5_000L,
            currency = CurrencyUnit.USD,
            retailerToken = retailerToken,
            ruleType = PromoCodeData.RuleType.STATIC,
            isOpeningOrderOnly = true,
            newBrandsOnly = true,
            country = Country.USA,
            deprecated = false,
            discountAmountMinor = 1_000L,
            discountPercentageCapMinor = 2_000L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbPromoCode = session.createYawnCriteria(DbPromoCodeTable) { promoCode ->
                addEq(promoCode.token, event.token)
            }.uniqueResult()

            assertThat(dbPromoCode).isNotNull()
            assertThat(dbPromoCode!!.code).isEqualTo("TESTCODE10")
            assertThat(dbPromoCode.type).isEqualTo(PromoCodeData.Type.BRAND_PROMO_CODE)
            assertThat(dbPromoCode.brandToken).isEqualTo(brandToken)
            assertThat(dbPromoCode.discountPercentage).isEqualTo(10L)
            assertThat(dbPromoCode.minimumOrderAmountCents).isEqualTo(5_000L)
            assertThat(dbPromoCode.currency).isEqualTo(CurrencyUnit.USD)
            assertThat(dbPromoCode.retailerToken).isEqualTo(retailerToken)
            assertThat(dbPromoCode.ruleType).isEqualTo(PromoCodeData.RuleType.STATIC)
            assertThat(dbPromoCode.isOpeningOrderOnly).isTrue()
            assertThat(dbPromoCode.newBrandsOnly).isTrue()
            assertThat(dbPromoCode.excludesFaireDirectOrders).isFalse()
            assertThat(dbPromoCode.country).isEqualTo(Country.USA)
            assertThat(dbPromoCode.deprecated).isFalse()
            assertThat(dbPromoCode.discountAmountMinor).isEqualTo(1_000L)
            assertThat(dbPromoCode.discountPercentageCapMinor).isEqualTo(2_000L)
        }
    }
}

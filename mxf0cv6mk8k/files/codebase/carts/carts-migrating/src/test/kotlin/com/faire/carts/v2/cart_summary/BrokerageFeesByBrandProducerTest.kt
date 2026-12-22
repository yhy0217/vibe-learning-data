package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.TaxDetail
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class BrokerageFeesByBrandProducerTest {

    private val producer = BrokerageFeesByBrandProducer()

    private val brandToken1 = Token.generate<BRAND>()
    private val brandToken2 = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD

    @Test
    fun `produce returns brokerage fees from tax details`() {
        val brokerageFee1 = moneyOf(10_00L, currency)
        val brokerageFee2 = moneyOf(20_00L, currency)

        val taxDetails1 = listOf(
            TaxDetail(
                taxType = "ESTIMATED_BROKERAGE_FEES",
                amount = brokerageFee1,
            ),
        )
        val taxDetails2 = listOf(
            TaxDetail(
                taxType = "ESTIMATED_BROKERAGE_FEES",
                amount = brokerageFee2,
            ),
        )

        val estimatedDutiesTaxesAndFeesForBrand = mapOf(
            brandToken1 to taxDetails1,
            brandToken2 to taxDetails2,
        )

        val result = producer.produce(
            currency = currency,
            estimatedDutiesTaxesAndFeesForBrand = estimatedDutiesTaxesAndFeesForBrand,
        )

        assertThat(result).isEqualTo(
            mapOf(
                brandToken1 to brokerageFee1,
                brandToken2 to brokerageFee2,
            ),
        )
    }

    @Test
    fun `produce excludes brands with null tax details`() {
        val brokerageFee1 = moneyOf(10_00L, currency)

        val taxDetails1 = listOf(
            TaxDetail(
                taxType = "ESTIMATED_BROKERAGE_FEES",
                amount = brokerageFee1,
            ),
        )

        val estimatedDutiesTaxesAndFeesForBrand = mapOf(
            brandToken1 to taxDetails1,
            brandToken2 to null,
        )

        val result = producer.produce(
            currency = currency,
            estimatedDutiesTaxesAndFeesForBrand = estimatedDutiesTaxesAndFeesForBrand,
        )

        assertThat(result).isEqualTo(mapOf(brandToken1 to brokerageFee1))
    }

    @Test
    fun `produce returns empty map when no brands provided`() {
        val result = producer.produce(
            currency = currency,
            estimatedDutiesTaxesAndFeesForBrand = mapOf(),
        )

        assertThat(result).isEmpty()
    }
}

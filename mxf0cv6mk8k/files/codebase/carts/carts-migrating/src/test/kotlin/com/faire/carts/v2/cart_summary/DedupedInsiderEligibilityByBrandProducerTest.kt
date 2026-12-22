package com.faire.carts.v2.cart_summary

import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class DedupedInsiderEligibilityByBrandProducerTest {
    private val freeShippingService = mockk<FreeShippingService>()
    private val producer = DedupedInsiderEligibilityByBrandProducer(freeShippingService = freeShippingService)

    private val retailer = Retailer(token = Token.generate<RETAILER>().id, country = "USA", currency = "USD")
    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val brand = Brand(token = brandToken.id)
    private val otherBrand = Brand(token = otherBrandToken.id)
    private val itemTotal = moneyOf(150_00L, "USD")
    private val otherItemTotal = moneyOf(80_00L, "USD")

    @Test
    fun `a brand is eligible when an Insider free shipping reason wins the dedup`() {
        stubReasons(
            brandToken to FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            otherBrandToken to FreeShippingReason.BRAND_DISCOUNT,
        )

        val result = produce()

        assertThat(result).isEqualTo(mapOf(brandToken to true, otherBrandToken to false))
    }

    @Test
    fun `dedups on each brand's item total`() {
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(
                retailer,
                mapOf(
                    brand to BrandCartAmounts(cartAmount = itemTotal, cartAmountAfterBrandLevelDiscounts = itemTotal),
                    otherBrand to BrandCartAmounts(
                        cartAmount = otherItemTotal,
                        cartAmountAfterBrandLevelDiscounts = otherItemTotal,
                    ),
                ),
            )
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_FLASH_SALE))

        val result = produce()

        assertThat(result).isEqualTo(mapOf(brandToken to true, otherBrandToken to false))
    }

    @Test
    fun `Insider-prefixed reasons outside the monolith's Insider free shipping set are not eligible`() {
        stubReasons(
            brandToken to FreeShippingReason.INSIDER_MEMBERSHIP5_EUROPE,
            otherBrandToken to FreeShippingReason.INSIDER_MEMBERSHIP_NO_FREE_SHIPPING_WITH_FAIRE_DIRECT,
        )

        val result = produce()

        assertThat(result).isEqualTo(mapOf(brandToken to false, otherBrandToken to false))
    }

    @Test
    fun `a requested brand without cart stats is keyed as not eligible`() {
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(
                retailer,
                mapOf(brand to BrandCartAmounts(cartAmount = itemTotal, cartAmountAfterBrandLevelDiscounts = itemTotal)),
            )
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING))

        val result = produce(brandStats = mapOf(brandToken to brandStats(brandToken, itemTotal)))

        assertThat(result).isEqualTo(mapOf(brandToken to true, otherBrandToken to false))
    }

    private fun stubReasons(vararg reasons: Pair<Token<BRAND>, FreeShippingReason>) {
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns reasons.associate { (token, reason) -> token to FreeShippingReasonAndInfo(reason) }
    }

    private fun produce(
        brandStats: Map<Token<BRAND>, BrandStats> = mapOf(
            brandToken to brandStats(brandToken, itemTotal),
            otherBrandToken to brandStats(otherBrandToken, otherItemTotal),
        ),
    ): Map<Token<BRAND>, Boolean> = producer.produce(
        retailer = retailer,
        brands = mapOf(brandToken to brand, otherBrandToken to otherBrand),
        brandStats = brandStats,
    )

    private fun brandStats(brandToken: Token<BRAND>, itemTotal: FaireMoney): BrandStats = BrandStats(
        brandToken = brandToken,
        brandName = "Brand ${brandToken.id}",
        minimumAmount = moneyOf(0L, "USD"),
        maximumAmount = moneyOf(1000_00L, "USD"),
        availableToShipTotal = itemTotal,
        itemTotal = itemTotal,
        originalItemTotal = itemTotal,
        amountBelowMinimum = moneyOf(0L, "USD"),
        amountOverMaximum = moneyOf(0L, "USD"),
        brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
    )
}

package com.faire.carts.v2.cart_summary

import com.faire.carts.FulfilledByFaireHelpers
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryFbfBenefitsCheckProducerTest {

    private val fulfilledByFaireHelpers = mockk<FulfilledByFaireHelpers>()
    private val producer = CartSummaryFbfBenefitsCheckProducer(fulfilledByFaireHelpers)

    @Test
    fun `produce returns true when FBF benefit brands are ready for checkout`() {
        val retailer = getRetailer()
        val brandCarts = listOf(getBrandCart())

        every {
            fulfilledByFaireHelpers.isFbfBenefitBrandsReadyForCheckout(
                retailer = retailer,
                retailerCurrency = CurrencyUnit.USD,
                brandCarts = brandCarts,
            )
        } returns true

        val result = producer.produce(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `produce returns false when FBF benefit brands are not ready for checkout`() {
        val retailer = getRetailer()
        val brandCarts = listOf(getBrandCart())

        every {
            fulfilledByFaireHelpers.isFbfBenefitBrandsReadyForCheckout(
                retailer = retailer,
                retailerCurrency = CurrencyUnit.USD,
                brandCarts = brandCarts,
            )
        } returns false

        val result = producer.produce(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `produce correctly delegates to FulfilledByFaireHelpers with empty brand carts`() {
        val retailer = getRetailer()
        val brandCarts = listOf<BrandCart>()

        every {
            fulfilledByFaireHelpers.isFbfBenefitBrandsReadyForCheckout(
                retailer = retailer,
                retailerCurrency = CurrencyUnit.EUR,
                brandCarts = brandCarts,
            )
        } returns false

        val result = producer.produce(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.EUR,
            brandCarts = brandCarts,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `produce handles multiple brand carts correctly`() {
        val retailer = getRetailer()
        val brandCarts = listOf(
            getBrandCart(),
            getBrandCart(),
            getBrandCart(),
        )

        every {
            fulfilledByFaireHelpers.isFbfBenefitBrandsReadyForCheckout(
                retailer = retailer,
                retailerCurrency = CurrencyUnit.GBP,
                brandCarts = brandCarts,
            )
        } returns true

        val result = producer.produce(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.GBP,
            brandCarts = brandCarts,
        )

        assertThat(result).isTrue()
    }

    private fun getRetailer(): Retailer = Retailer(
        token = Token.generate<RETAILER>().id,
        currency = "USD",
    )

    private fun getBrandCart(): BrandCart = BrandCart(
        brandToken = Token.generate<BRAND>().id,
        items = listOf(
            CartItem(
                token = Token.generate<CART_ITEM>().id,
                totalPrice = FaireMoney(amountCents = 5000L, currency = "USD"),
            ),
        ),
        fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
    )
}

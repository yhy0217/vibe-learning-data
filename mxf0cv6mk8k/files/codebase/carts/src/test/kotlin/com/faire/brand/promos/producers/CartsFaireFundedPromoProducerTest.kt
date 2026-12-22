package com.faire.brand.promos.producers

import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartRetailerFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireFundedPromo.PromoType
import com.faire.proto.data.FaireFundedPromo.PromoType.OPENING_ORDER_DISCOUNT
import com.faire.proto.data.Offer.DiscountBenefitLevel
import com.faire.test.asserts.containsExactly
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartsFaireFundedPromoProducerTest {
    private val faireFundedPromoServiceStub = mockk<FaireFundedPromoService>()
    private val producer = CartsFaireFundedPromoProducer(faireFundedPromoServiceStub)

    @Test
    fun `produces returns empty map when no brand tokens exist`() {
        val cartRetailer = CartRetailerFixture.create()

        every {
            faireFundedPromoServiceStub.getFaireFundedPromos(
                brands = listOf(),
                retailer = cartRetailer.toFaireFundedPromoRetailer(),
                excludeLevelDiscounts = setOf(),
            )
        } returns mapOf()

        assertThat(producer.produces(cartRetailer, mapOf())).isEmpty()
    }

    @Test
    fun `produces returns multiple promos when multiple brand tokens exist`() {
        val cartBrand1 = CartBrandFixture.create()
        val cartBrand2 = CartBrandFixture.create()
        val cartBrands = mapOf(cartBrand1.token to cartBrand1, cartBrand2.token to cartBrand2)
        val expectedPromo1 = createFaireFundedPromo()
        val expectedPromo2 = createFaireFundedPromo(
            type = OPENING_ORDER_DISCOUNT,
            discountLevel = DiscountBenefitLevel.BRAND_ORDER,
        )
        val cartRetailer = CartRetailerFixture.create()

        every {
            faireFundedPromoServiceStub.getFaireFundedPromos(
                brands = cartBrands.values.map { it.toFaireFundedPromoBrand() },
                retailer = cartRetailer.toFaireFundedPromoRetailer(),
                excludeLevelDiscounts = setOf(),
            )
        } returns mapOf(
            cartBrand1.token to expectedPromo1,
            cartBrand2.token to expectedPromo2,
        )

        assertThat(producer.produces(cartRetailer, cartBrands)).containsExactly(
            cartBrand1.token to expectedPromo1,
            cartBrand2.token to expectedPromo2,
        )
    }

    @Test
    fun `produces handles empty result from service`() {
        val cartBrand1 = CartBrandFixture.create()
        val cartBrands = mapOf(cartBrand1.token to cartBrand1)
        val cartRetailer = CartRetailerFixture.create()

        every {
            faireFundedPromoServiceStub.getFaireFundedPromos(
                brands = cartBrands.values.map { it.toFaireFundedPromoBrand() },
                retailer = cartRetailer.toFaireFundedPromoRetailer(),
                excludeLevelDiscounts = setOf(),
            )
        } returns mapOf()

        assertThat(producer.produces(cartRetailer, cartBrands)).isEmpty()
    }

    @Test
    fun `produces handles partial results from service`() {
        val cartBrand1 = CartBrandFixture.create()
        val cartBrand2 = CartBrandFixture.create()
        val cartBrand3 = CartBrandFixture.create()
        val cartBrands = mapOf(cartBrand1.token to cartBrand1, cartBrand2.token to cartBrand2, cartBrand3.token to cartBrand3)
        val cartRetailer = CartRetailerFixture.create()
        val expectedPromo1 = createFaireFundedPromo()

        every {
            faireFundedPromoServiceStub.getFaireFundedPromos(
                brands = cartBrands.values.map { it.toFaireFundedPromoBrand() },
                retailer = cartRetailer.toFaireFundedPromoRetailer(),
                excludeLevelDiscounts = setOf(),
            )
        } returns mapOf(cartBrand1.token to expectedPromo1)

        assertThat(producer.produces(cartRetailer, cartBrands)).containsExactly(cartBrand1.token to expectedPromo1)
    }

    private fun createFaireFundedPromo(
        type: PromoType = PromoType.FIRST_ORDER_INCENTIVE,
        discountLevel: DiscountBenefitLevel = DiscountBenefitLevel.ORDER,
    ): FaireFundedPromo {
        return FaireFundedPromo(
            percentBps = 15_00L,
            endDate = 1700000000L,
            promoType = type,
            discountLevel = discountLevel,
        )
    }
}

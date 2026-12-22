package com.faire.carts.producers

import com.faire.brand.promos.AbandonedCartExpiryProvider
import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.PromoStatus
import com.faire.brand.promos.TestCartPromoFixtures
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.BrandPromoCollection
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartPromoStatusProducerTest {
    private val clock = TestClock()
    private val abandonedCartExpiryProvider = mockk<AbandonedCartExpiryProvider>(relaxed = true)
    private val producer = CartPromoStatusProducer(
        clock = clock,
        promoEligibilityResolver = TestCartPromoFixtures.brandCartPromoEligibilityResolver(abandonedCartExpiryProvider),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val cartRetailer = mockk<CartRetailer>(relaxed = true) {
        every { token } returns retailerToken
    }

    @Test
    fun `maps resolved promo statuses per brand and omits brands without an active promo`() {
        val brandWithPromo = Token.generate<BRAND>()
        val brandWithoutPromo = Token.generate<BRAND>()
        val promo = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            type = BrandPromoCollection.Type.TIERED,
            program = BrandPromoCollection.Program.BRAND_PROMOTION,
            retailerAudience = BrandPromoCollection.RetailerAudience.ALL_RETAILERS,
            endAt = clock.currentDateTime().plusDays(2).plusHours(12).millis,
        )

        val result = producer.produces(
            brandTokens = setOf(brandWithPromo, brandWithoutPromo),
            brandPromoCollectionsByBrandToken = mapOf(brandWithPromo to listOf(promo)),
            cartRetailer = cartRetailer,
        )

        assertThat(result).containsExactlyEntriesOf(
            mapOf(brandWithPromo to CartPromoStatus(status = PromoStatus.ENDING_SOON, daysLeft = 2)),
        )
    }
}

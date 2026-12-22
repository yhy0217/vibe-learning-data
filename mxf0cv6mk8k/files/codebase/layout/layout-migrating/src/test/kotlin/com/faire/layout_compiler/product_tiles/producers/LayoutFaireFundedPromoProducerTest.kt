package com.faire.layout_compiler.product_tiles.producers

import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireFundedPromo.PromoType.EUROPE_LOCAL_DISCOUNT
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_TILE)
internal class LayoutFaireFundedPromoProducerTest {
    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val producer = LayoutFaireFundedPromoProducer(faireFundedPromoService)

    @Test
    fun `pairs each brand's faire funded promo with its european local discount`() {
        val promoBrandToken = Token.generate<BRAND>()
        val discountBrandToken = Token.generate<BRAND>()
        val faireFundedPromo = mockk<FaireFundedPromo>()
        val europeanLocalDiscount = mockk<FaireFundedPromo>()
        stubPromoService(
            faireFundedPromos = mapOf(promoBrandToken to faireFundedPromo),
            europeanLocalDiscounts = mapOf(discountBrandToken to europeanLocalDiscount),
        )

        val result = producer.produces(
            layoutBrands = listOf(layoutBrand(promoBrandToken), layoutBrand(discountBrandToken)),
            layoutRetailer = null,
        )

        assertThat(result.getValue(promoBrandToken).faireFundedPromo).isEqualTo(faireFundedPromo)
        assertThat(result.getValue(promoBrandToken).europeanLocalDiscount).isNull()
        assertThat(result.getValue(discountBrandToken).faireFundedPromo).isNull()
        assertThat(result.getValue(discountBrandToken).europeanLocalDiscount).isEqualTo(europeanLocalDiscount)
    }

    @Test
    fun `returns an entry for every brand even when it has no promos`() {
        val brandToken = Token.generate<BRAND>()
        stubPromoService(faireFundedPromos = mapOf(), europeanLocalDiscounts = mapOf())

        val result = producer.produces(layoutBrands = listOf(layoutBrand(brandToken)), layoutRetailer = null)

        assertThat(result.keys).containsExactly(brandToken)
        assertThat(result.getValue(brandToken).faireFundedPromo).isNull()
        assertThat(result.getValue(brandToken).europeanLocalDiscount).isNull()
    }

    @Test
    fun `returns no promos when there are no brands`() {
        val result = producer.produces(layoutBrands = listOf(), layoutRetailer = null)

        assertThat(result).isEmpty()
    }

    private fun stubPromoService(
        faireFundedPromos: Map<Token<BRAND>, FaireFundedPromo>,
        europeanLocalDiscounts: Map<Token<BRAND>, FaireFundedPromo>,
    ) {
        every {
            faireFundedPromoService.getFaireFundedPromos(
                brands = any<List<FaireFundedPromoService.FaireFundedPromoBrand>>(),
                retailer = any(),
                excludeLevelDiscounts = any(),
            )
        } returns faireFundedPromos
        every {
            faireFundedPromoService.getFaireFundedPromo(
                brands = any<List<FaireFundedPromoService.FaireFundedPromoBrand>>(),
                retailer = any(),
                type = EUROPE_LOCAL_DISCOUNT,
            )
        } returns europeanLocalDiscounts
    }

    private fun layoutBrand(brandToken: Token<BRAND>): LayoutBrand {
        return LayoutBrand(
            token = brandToken.id,
            name = "Test Brand",
        )
    }
}

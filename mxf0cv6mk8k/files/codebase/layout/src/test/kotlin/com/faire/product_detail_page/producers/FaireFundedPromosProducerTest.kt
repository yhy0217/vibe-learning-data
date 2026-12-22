package com.faire.product_detail_page.producers

import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireFundedPromo.PromoType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FaireFundedPromosProducerTest {

    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val producer = FaireFundedPromosProducer(faireFundedPromoService = faireFundedPromoService)

    private val brandToken = "b_brand".toToken<BRAND>()

    @Test
    fun `produces returns both the general and european local discount promos for the brand`() {
        val generalPromo = mockk<FaireFundedPromo>()
        val europeanPromo = mockk<FaireFundedPromo>()
        every {
            faireFundedPromoService.getFaireFundedPromosForCurrentSession(setOf(brandToken))
        } returns mapOf(brandToken to generalPromo)
        every {
            faireFundedPromoService.getFaireFundedPromoForCurrentSession(
                brandTokens = setOf(brandToken),
                type = PromoType.EUROPE_LOCAL_DISCOUNT,
            )
        } returns mapOf(brandToken to europeanPromo)

        val result = producer.produces(brandToken)

        assertThat(result.faireFundedPromos).isEqualTo(mapOf(brandToken to generalPromo))
        assertThat(result.europeanLocalDiscountPromos).isEqualTo(mapOf(brandToken to europeanPromo))
    }

    @Test
    fun `produces returns empty maps when the brand has no faire funded promos`() {
        every {
            faireFundedPromoService.getFaireFundedPromosForCurrentSession(setOf(brandToken))
        } returns mapOf()
        every {
            faireFundedPromoService.getFaireFundedPromoForCurrentSession(
                brandTokens = setOf(brandToken),
                type = PromoType.EUROPE_LOCAL_DISCOUNT,
            )
        } returns mapOf()

        val result = producer.produces(brandToken)

        assertThat(result.faireFundedPromos).isEmpty()
        assertThat(result.europeanLocalDiscountPromos).isEmpty()
    }
}

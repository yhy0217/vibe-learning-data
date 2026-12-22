package com.faire.carts.v2.cart_summary

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoDiscountAmount
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class BrandCartSummaryFreeShippingDeduperTest {
    @Test
    fun `drops a promo whose only benefit is free shipping`() {
        val promos = listOf(BrandPromo(minimumCents = 1_00L, freeShipping = true))

        assertThat(BrandCartSummaryFreeShippingDeduper.dedupeFreeShipping(promos, ::noFreeShippingDescription))
            .isEmpty()
    }

    @Test
    fun `keeps discount but drops free shipping on a promo with a percentage discount`() {
        val promos = listOf(BrandPromo(minimumCents = 1_00L, discountBps = 15_00L, freeShipping = true))

        val result = BrandCartSummaryFreeShippingDeduper
            .dedupeFreeShipping(promos, ::noFreeShippingDescription).single()

        assertThat(result.freeShipping).isFalse()
        assertThat(result.discountBps).isEqualTo(15_00L)
    }

    @Test
    fun `regenerates short and long descriptions without free shipping copy`() {
        val promos = listOf(
            BrandPromo(
                minimumCents = 1_00L,
                discountBps = 15_00L,
                freeShipping = true,
                shortDescription = "15% off & free shipping",
                longDescription = "15% off & free shipping",
            ),
        )

        val result = BrandCartSummaryFreeShippingDeduper
            .dedupeFreeShipping(promos, ::noFreeShippingDescription).single()

        assertThat(result.shortDescription).isEqualTo("15% off")
        assertThat(result.longDescription).isEqualTo("15% off")
    }

    @Test
    fun `keeps free shipping dropped but discount retained for amount and tiered discounts`() {
        val amountPromo = BrandPromo(discountAmount = FaireMoney(amountCents = 5_00L), freeShipping = true)
        val tieredPromo = BrandPromo(
            discountAmounts = listOf(BrandPromoDiscountAmount(discountAmount = FaireMoney(amountCents = 3_00L))),
            freeShipping = true,
        )

        val result = BrandCartSummaryFreeShippingDeduper
            .dedupeFreeShipping(listOf(amountPromo, tieredPromo), ::noFreeShippingDescription)

        assertThat(result).hasSize(2)
        assertThat(result).allMatch { it.freeShipping == false }
    }

    @Test
    fun `keeps free shipping dropped but discount retained for a deprecated discountCents promo`() {
        val promos = listOf(BrandPromo(discountCents = 5_00L, freeShipping = true))

        val result = BrandCartSummaryFreeShippingDeduper
            .dedupeFreeShipping(promos, ::noFreeShippingDescription).single()

        assertThat(result.freeShipping).isFalse()
        assertThat(result.discountCents).isEqualTo(5_00L)
    }

    @Test
    fun `keeps discount and regenerates description for a promo that never had free shipping`() {
        val promos = listOf(
            BrandPromo(discountBps = 10_00L, freeShipping = false, shortDescription = "10% off"),
        )

        val result = BrandCartSummaryFreeShippingDeduper
            .dedupeFreeShipping(promos, ::noFreeShippingDescription).single()

        assertThat(result.freeShipping).isFalse()
        assertThat(result.discountBps).isEqualTo(10_00L)
        assertThat(result.shortDescription).isEqualTo("10% off")
    }

    private fun noFreeShippingDescription(promo: BrandPromo): String =
        "${(promo.discountBps ?: 0L) / 100L}% off"
}

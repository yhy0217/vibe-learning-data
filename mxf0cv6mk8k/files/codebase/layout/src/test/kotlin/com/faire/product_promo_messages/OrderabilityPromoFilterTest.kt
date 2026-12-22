package com.faire.product_promo_messages

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.ProductsQueries.ProductOrderabilityCounts
import com.faire.product_promo_messages.OrderabilityPromoFilter.filterForOrderability
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ALL_PRODUCTS_TOKEN = "bp_all_products"
private const val ONLY_IMMEDIATE_TOKEN = "bp_only_immediate"
private const val ONLY_IMMEDIATE_DISCOUNTED_TOKEN = "bp_only_immediate_discounted"

/**
 * The two filtered branches drop different things, which is why all three ship-availability values appear in
 * every case: a fully preorderable product drops everything `discountAsapOnly()` matches (both immediate
 * variants), while a mixed product drops only `ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED`.
 */
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class OrderabilityPromoFilterTest {
    private val allPromos = listOf(
        BrandPromo(token = ALL_PRODUCTS_TOKEN, shipAvailability = ALL_PRODUCTS),
        BrandPromo(token = ONLY_IMMEDIATE_TOKEN, shipAvailability = ONLY_IMMEDIATE_PRODUCTS),
        BrandPromo(token = ONLY_IMMEDIATE_DISCOUNTED_TOKEN, shipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED),
    )

    @Test
    fun `a fully preorderable product drops every immediate-only promo`() {
        val counts = ProductOrderabilityCounts(
            preorderableOptionsCount = 4L,
            immediatelyOrderableOptionsCount = 0L,
        )

        assertThat(filterForOrderability(allPromos, counts).map { it.token })
            .containsExactly(ALL_PRODUCTS_TOKEN)
    }

    @Test
    fun `a product with both preorderable and immediate options drops only the discounted-immediate promo`() {
        val counts = ProductOrderabilityCounts(
            preorderableOptionsCount = 2L,
            immediatelyOrderableOptionsCount = 3L,
        )

        assertThat(filterForOrderability(allPromos, counts).map { it.token })
            .containsExactly(ALL_PRODUCTS_TOKEN, ONLY_IMMEDIATE_TOKEN)
    }

    @Test
    fun `a product with no preorderable options keeps every promo`() {
        val counts = ProductOrderabilityCounts(
            preorderableOptionsCount = 0L,
            immediatelyOrderableOptionsCount = 5L,
        )

        assertThat(filterForOrderability(allPromos, counts).map { it.token })
            .containsExactlyElementsOf(allPromos.map { it.token })
    }

    /**
     * Pins the monolith's null semantics. `isProductOrderabilityMixed()` compares through a safe call, so absent
     * counts give `null != 0L` on both sides and the product is treated as mixed. Treating absent counts as
     * "not mixed" instead would keep the discounted-immediate promo, which is the divergence this guards.
     */
    @Test
    fun `a product with no replicated orderability counts is treated as mixed`() {
        assertThat(filterForOrderability(allPromos, orderabilityCounts = null).map { it.token })
            .containsExactly(ALL_PRODUCTS_TOKEN, ONLY_IMMEDIATE_TOKEN)
    }

    @Test
    fun `filtering an empty promo list yields an empty list`() {
        val counts = ProductOrderabilityCounts(
            preorderableOptionsCount = 1L,
            immediatelyOrderableOptionsCount = 1L,
        )

        assertThat(filterForOrderability(promos = listOf(), orderabilityCounts = counts)).isEmpty()
    }
}

package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.ProductPreorderabilityInfo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.BrandPromoCollection.Program.BRAND_PROMOTION
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class PromotionalEventHighlightedProductsProducerTest {
    private val producer = PromotionalEventHighlightedProductsProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    @Requirement("TILEENRICH-13")
    fun `highlights a product whose brand is in the event and has a brand-funded shop-wide promo`() {
        assertThat(highlightedProducts(preorderability(), brandFundedPromo())).containsExactly(productToken)
    }

    @Test
    @Requirement("TILEENRICH-13")
    fun `does not highlight a product when the market badge is not included`() {
        assertThat(highlightedProducts(preorderability(), brandFundedPromo(), shouldIncludeMarketBadge = false)).isEmpty()
    }

    @Test
    @Requirement("TILEENRICH-13")
    fun `does not highlight a product whose brand is not in the event`() {
        assertThat(highlightedProducts(preorderability(), brandFundedPromo(), highlightedBrandTokens = setOf())).isEmpty()
    }

    @Test
    @Requirement("TILEENRICH-13")
    fun `does not highlight a preorderable product when the promo excludes preorders`() {
        val promo = brandFundedPromo().copy(productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED)

        assertThat(highlightedProducts(preorderability(preorderable = true), promo)).isEmpty()
    }

    @Test
    @Requirement("TILEENRICH-13")
    fun `highlights a ready-to-ship product when the promo excludes preorders`() {
        val promo = brandFundedPromo().copy(productShipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED)

        assertThat(highlightedProducts(preorderability(), promo)).containsExactly(productToken)
    }

    private fun highlightedProducts(
        preorderability: ProductPreorderabilityInfo,
        brandPromo: BrandPromoCollection,
        highlightedBrandTokens: Set<Token<BRAND>> = setOf(brandToken),
        shouldIncludeMarketBadge: Boolean = true,
    ): Set<Token<PRODUCT>> {
        return producer.produces(
            productPreorderabilityInfo = listOf(preorderability),
            catalogPromotionsByBrandToken = mapOf(brandToken to listOf(brandPromo)),
            highlightedForEventBrandTokens = highlightedBrandTokens,
            shouldIncludeMarketBadge = shouldIncludeMarketBadge,
        )
    }

    private fun preorderability(preorderable: Boolean = false): ProductPreorderabilityInfo {
        return ProductPreorderabilityInfo(
            token = productToken,
            brandToken = brandToken,
            preorderable = preorderable,
            isOnlyPreorderable = preorderable,
            hasAts = !preorderable,
            hasMixedShipDates = false,
        )
    }

    private fun brandFundedPromo(): BrandPromoCollection {
        return BrandPromoCollection(type = TIERED, program = BRAND_PROMOTION)
    }
}

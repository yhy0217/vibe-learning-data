package com.faire.shop_integration.converters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.converters.ShopifyProductOutOfStockPolicyResolver.VariantAgreement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ShopifyProductOutOfStockPolicyResolverTest {
    @Test
    fun `every option continuing to sell resolves to true`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.determineProductSellsWhenOutOfStock(listOf(true, true, true))).isTrue()
    }

    @Test
    fun `any option denying resolves to false`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.determineProductSellsWhenOutOfStock(listOf(true, false, true))).isFalse()
    }

    @Test
    fun `any option never synced resolves to false`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.determineProductSellsWhenOutOfStock(listOf(true, null, true))).isFalse()
    }

    @Test
    fun `no options resolves to false`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.determineProductSellsWhenOutOfStock(listOf())).isFalse()
    }

    @Test
    fun `variants that all continue selling agree`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf(true, true))).isEqualTo(VariantAgreement.AGREE)
    }

    @Test
    fun `variants that all deny agree`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf(false, false))).isEqualTo(VariantAgreement.AGREE)
    }

    @Test
    fun `variants that deny or were never synced agree`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf(false, null))).isEqualTo(VariantAgreement.AGREE)
    }

    @Test
    fun `a single variant agrees`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf(null))).isEqualTo(VariantAgreement.AGREE)
    }

    @Test
    fun `a continuing variant alongside a denying variant disagrees`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf(true, false))).isEqualTo(VariantAgreement.DISAGREE)
    }

    @Test
    fun `a continuing variant alongside a never synced variant disagrees`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf(true, null))).isEqualTo(VariantAgreement.DISAGREE)
    }

    @Test
    fun `no variants resolves to no variants`() {
        assertThat(ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(listOf())).isEqualTo(VariantAgreement.NO_VARIANTS)
    }
}

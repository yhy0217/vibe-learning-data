package com.faire.shop_integration.faire.brand.admin

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminPosProductInventoryResolverTest {
    private val shopifyCaseSizeResolver = ShopifyProductCaseSizeResolver()

    @Test
    fun `matched option with caseSize 1`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = true,
            syncedLocationQuantity = 64L,
            allLocationQuantity = 64L,
            unitMultiplier = null,
            shopifySellingMethod = ShopifySellingMethod.UNIT,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = false,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        with(values) {
            assertThat(effectiveCaseSize).isEqualTo(1L)
            assertThat(shopifyInventoryQuantity).isEqualTo(64L)
        }
    }

    @Test
    fun `matched option with caseSize 3`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = true,
            syncedLocationQuantity = 64L,
            allLocationQuantity = 64L,
            unitMultiplier = 3L,
            shopifySellingMethod = ShopifySellingMethod.CASE,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = false,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        with(values) {
            assertThat(shopifyInventoryQuantity).isEqualTo(64L)
            assertThat(effectiveCaseSize).isEqualTo(3L)
        }
    }

    @Test
    fun `tracked option with no inventory-count rows reports zero rather than null`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = true,
            syncedLocationQuantity = null,
            allLocationQuantity = null,
            unitMultiplier = null,
            shopifySellingMethod = ShopifySellingMethod.UNIT,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = false,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        with(values) {
            assertThat(shopifyInventoryQuantity).isEqualTo(0L)
            assertThat(shopifyInventoryQuantityAllLocations).isEqualTo(0L)
        }
    }

    @Test
    fun `unmatched option has null effectiveCaseSize but keeps Shopify quantities`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = false,
            syncedLocationQuantity = 64L,
            allLocationQuantity = 80L,
            unitMultiplier = null,
            shopifySellingMethod = ShopifySellingMethod.UNIT,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = false,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        with(values) {
            assertThat(effectiveCaseSize).isNull()
            assertThat(shopifyInventoryQuantity).isEqualTo(64L)
            assertThat(shopifyInventoryQuantityAllLocations).isEqualTo(80L)
        }
    }

    @Test
    fun `untracked option reports null Shopify quantity instead of zero`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = false,
            isMatched = true,
            syncedLocationQuantity = 0L,
            allLocationQuantity = 0L,
            unitMultiplier = null,
            shopifySellingMethod = ShopifySellingMethod.UNIT,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = false,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        with(values) {
            assertThat(shopifyInventoryQuantity).isNull()
            assertThat(shopifyInventoryQuantityAllLocations).isNull()
        }
    }

    @Test
    fun `synced-location and all-location quantities are surfaced independently`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = true,
            syncedLocationQuantity = 64L,
            allLocationQuantity = 96L,
            unitMultiplier = null,
            shopifySellingMethod = ShopifySellingMethod.UNIT,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = false,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        with(values) {
            assertThat(shopifyInventoryQuantity).isEqualTo(64L)
            assertThat(shopifyInventoryQuantityAllLocations).isEqualTo(96L)
            assertThat(shopifyInventoryQuantity).isNotEqualTo(shopifyInventoryQuantityAllLocations)
        }
    }

    @Test
    fun `legacy case-pack logic uses the unit multiplier directly`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = true,
            syncedLocationQuantity = 64L,
            allLocationQuantity = 64L,
            unitMultiplier = 3L,
            shopifySellingMethod = ShopifySellingMethod.CASE,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = true,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        assertThat(values.effectiveCaseSize).isEqualTo(3L)
    }

    @Test
    fun `legacy case-pack logic falls back to 1 when the unit multiplier is missing`() {
        val values = AdminPosProductInventoryResolver.resolve(
            trackInventory = true,
            isMatched = true,
            syncedLocationQuantity = 64L,
            allLocationQuantity = 64L,
            unitMultiplier = null,
            shopifySellingMethod = ShopifySellingMethod.CASE,
            defaultCaseSize = 1L,
            useLegacyCasePackLogic = true,
            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
        )

        assertThat(values.effectiveCaseSize).isEqualTo(1L)
    }
}

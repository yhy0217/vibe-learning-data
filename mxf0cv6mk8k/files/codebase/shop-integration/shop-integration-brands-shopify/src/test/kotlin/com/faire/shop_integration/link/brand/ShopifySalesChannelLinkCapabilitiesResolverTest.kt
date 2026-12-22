package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FakeSettings
import com.faire.settings.ShopifyOAuthSetting
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216
import com.faire.shop_integration.pos.shopify.ShopifySalesChannelOAuthPermissionsProvider
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify.ShopifyAccessScopes
import com.faire.shop_integration.syncpos.common.LinkCapability
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelLinkCapabilitiesResolverTest {
    private val settings = FakeSettings.create(definitions = setOf(ShopifyOAuthSetting))
    private val permissionsProvider = mockk<ShopifySalesChannelOAuthPermissionsProvider> {
        every { getPermissions() } returns listOf(ShopifyAccessScopes.READ_PRODUCTS, ShopifyAccessScopes.READ_ORDERS)
    }
    private val resolver = ShopifySalesChannelLinkCapabilitiesResolver(
        settings = settings,
        shopifySalesChannelOAuthPermissionsProvider = permissionsProvider,
    )
    private val shopifyStoreId = ShopifyStoreId.fromMerchantId("test-shop")
    private val requestedCapabilities = setOf(LinkCapability.PRODUCT_PULL, LinkCapability.ORDER_PULL) +
        DbBrandLink.SHOPIFY_SALES_CHANNEL_DEFAULT_ABILITIES

    @Test
    fun `uses only the granted scopes when enabled`() {
        val capabilities = resolver.resolve(
            shopifyStoreId = shopifyStoreId,
            grantedScopes = setOf(ShopifyAccessScopes.READ_INVENTORY, ShopifyAccessScopes.READ_ALL_ORDERS),
        )

        assertThat(capabilities)
            .containsExactlyInAnyOrder(LinkCapability.INVENTORY_PULL, LinkCapability.ALL_ORDERS_ACCESS)
    }

    @Test
    fun `sets no scope-backed capabilities when Shopify reports no granted scopes`() {
        val capabilities = resolver.resolve(shopifyStoreId = shopifyStoreId, grantedScopes = setOf())

        assertThat(capabilities).isEmpty()
    }

    @Test
    fun `uses the requested permissions when disabled`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216, false)

        val capabilities = resolver.resolve(
            shopifyStoreId = shopifyStoreId,
            grantedScopes = setOf(ShopifyAccessScopes.READ_INVENTORY),
        )

        assertThat(capabilities).isEqualTo(requestedCapabilities)
    }
}

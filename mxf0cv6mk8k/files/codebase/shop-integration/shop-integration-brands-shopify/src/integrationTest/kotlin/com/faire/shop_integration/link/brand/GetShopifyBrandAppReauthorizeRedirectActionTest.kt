package com.faire.shop_integration.link.brand

import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopifyOAuthSetting
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.shopify.ShopifyAccessScopes
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_STORE_ID = "test-store-id"
private const val FAKE_PUBLIC_KEY = "fake_public_key"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetShopifyBrandAppReauthorizeRedirectActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var salesChannelAppApiKeys: ShopifyApiKeyProvider.ApiKeys

    @BeforeEach
    fun setUp() {
        salesChannelAppApiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys()
        configVars.overrideConfigValue(salesChannelAppApiKeys.publicKey, FAKE_PUBLIC_KEY)

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(TEST_STORE_ID)
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }

    @Test
    fun `returns reauthorize redirect URL when brand does not have all permissions`() {
        val response = brandsPosTester.getReauthorizeRedirect()
        with(response.reauthorizeRedirectUrl!!.toHttpUrl()) {
            assertThat(host).isEqualTo("$TEST_STORE_ID.myshopify.com")
            assertThat(queryParameter("client_id")).isEqualTo(FAKE_PUBLIC_KEY)
            assertThat(queryParameter("redirect_uri")).isEqualTo("https://shop-integration.api.faire.com/retailers-pos-api/shopify/oauth-result")
            assertThat(queryParameter("scope")).isEqualTo(
                (settings.get(ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS) + ShopifyAccessScopes.READ_ALL_ORDERS)
                    .joinToString(","),
            )
        }
        assertThat(response.requiresReauth).isTrue()
    }

    @Test
    fun `does not return reauthorize redirect URL when brand has all permissions`() {
        shopifyClient.setAccessScopes(
            scopes = settings.get(ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS) + ShopifyAccessScopes.READ_ALL_ORDERS,
            merchantId = TEST_STORE_ID,
        )
        val response = brandsPosTester.getReauthorizeRedirect()
        with(response) {
            assertThat(reauthorizeRedirectUrl).isNull()
            assertThat(requiresReauth).isFalse()
        }
    }

    @Test
    fun `returns reauthorize redirect URL when the read all orders toggle is enabled and brand has not granted read_all_orders`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210, true)
        shopifyClient.setAccessScopes(
            scopes = settings.get(ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS),
            merchantId = TEST_STORE_ID,
        )

        assertThat(brandsPosTester.getReauthorizeRedirect().requiresReauth).isTrue()
    }

    @Test
    fun `does not return reauthorize redirect URL when the read all orders toggle is disabled and brand has not granted read_all_orders`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SALES_CHANNEL_READ_ALL_ORDERS_261210, false)
        shopifyClient.setAccessScopes(
            scopes = settings.get(ShopifyOAuthSetting.SHOPIFY_SALES_CHANNEL_OAUTH_PERMISSIONS),
            merchantId = TEST_STORE_ID,
        )

        assertThat(brandsPosTester.getReauthorizeRedirect().requiresReauth).isFalse()
    }
}

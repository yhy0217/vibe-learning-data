package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.pos.shopify.FakeShopifySignatureValidator
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookEventAction
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.isUnauthenticated
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifySalesChannelWebhookSignatureTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var shopifyWebhookEventAction: ShopifyWebhookEventAction

    @Inject
    private lateinit var shopifySignatureValidator: FakeShopifySignatureValidator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `return unauthenticated error if webhook signature is invalid or missing`() {
        // invalid signature
        shopifySignatureValidator.failSignatureValidation = true
        actionScope.create(
            mapOf(
                keyOf<HttpCall>() to FakeHttpCall(
                    requestHeaders = Headers.Builder()
                        .add(ShopifyWebhookEventAction.SHOPIFY_TOPIC_HEADER, "inventory_levels/update")
                        .add(ShopifyWebhookEventAction.SHOPIFY_HMAC_HEADER, "invalid key")
                        .add(ShopifyWebhookEventAction.SHOPIFY_SHOP_DOMAIN_HEADER, brandsPosTester.posMerchantId)
                        .build(),
                ),
            ),
        ).inScope {
            assertThatThrownBy {
                shopifyWebhookEventAction.onShopifySalesChannelWebhookEvent()
            }.isUnauthenticated()
        }

        // missing signature
        shopifySignatureValidator.failSignatureValidation = false
        actionScope.create(
            mapOf(
                keyOf<HttpCall>() to FakeHttpCall(
                    requestHeaders = Headers.Builder()
                        .add(ShopifyWebhookEventAction.SHOPIFY_TOPIC_HEADER, "inventory_levels/update")
                        .add(ShopifyWebhookEventAction.SHOPIFY_SHOP_DOMAIN_HEADER, brandsPosTester.posMerchantId)
                        .build(),
                ),
            ),
        ).inScope {
            assertThatThrownBy {
                shopifyWebhookEventAction.onShopifySalesChannelWebhookEvent()
            }.isUnauthenticated()
        }
    }
}

package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookTopicsProvider
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhooks
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandShopifyWebhookTopicsProvider @Inject internal constructor() : ShopifyWebhookTopicsProvider {
    override fun getAdditionalWebhookTopics(): List<String> {
        return ShopifyWebhooks.SHOPIFY_PRODUCT_LISTING_WEBHOOKS + ShopifyWebhooks.SHOPIFY_INVENTORY_ITEM_WEBHOOKS +
            ShopifyWebhooks.SHOPIFY_SELLING_PLAN_GROUP_WEBHOOKS
    }
}

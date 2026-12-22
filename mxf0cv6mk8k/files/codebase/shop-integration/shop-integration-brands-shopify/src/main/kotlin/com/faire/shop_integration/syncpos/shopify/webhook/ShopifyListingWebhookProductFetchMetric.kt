package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShopifyListingWebhookProductFetchMetric : LongCounterMetric<ShopifyListingWebhookProductFetchMetric>(
    MetricDefinition(
        name = "faire.shopify.listing_webhook_product_fetch",
        description = """
            Counts how product listing webhooks resolved the one product they name, by outcome. Only saved and
            already_present settle the product; every other outcome leaves it to the store-wide product pull.
        """.trimIndent(),
        unit = MetricUnit.UNIT,
        productArea = ProductArea.BRAND_SHOPIFY_DATA_REPLICATION,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    enum class Outcome {
        SAVED,
        ALREADY_PRESENT,
        NOT_FOUND,
        UNPUBLISHED,
        CAPPED,
        THROTTLED,
        FAILED,
    }

    object Labels : MetricLabels<ShopifyListingWebhookProductFetchMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }
}

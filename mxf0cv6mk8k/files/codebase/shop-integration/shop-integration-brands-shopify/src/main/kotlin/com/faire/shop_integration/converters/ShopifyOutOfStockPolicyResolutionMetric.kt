package com.faire.shop_integration.converters

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shop_integration.converters.ShopifyProductOutOfStockPolicyResolver.VariantAgreement

internal object ShopifyOutOfStockPolicyResolutionMetric : LongCounterMetric<ShopifyOutOfStockPolicyResolutionMetric>(
    MetricDefinition(
        name = "faire.shop_integration.brand.shopify.out_of_stock_policy.resolution",
        description = "Count of Shopify products whose variant inventory policies were aggregated into a Faire " +
            "allowSalesWhenOutOfStock value, for brands opted in to out-of-stock policy sync.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC,
        labels = listOf(
            Labels.PATH,
            Labels.OUTCOME,
            Labels.VARIANT_AGREEMENT,
            Labels.HAS_UNKNOWN_POLICY,
        ),
    ),
) {
    enum class Path {
        PUSH,
        CREATE,
    }

    enum class Outcome {
        CONTINUE,
        DENY,
    }

    object Labels : MetricLabels<ShopifyOutOfStockPolicyResolutionMetric>() {
        val PATH = enumLabel<Path>(
            name = "path",
            description = "Whether the policy was pushed to an existing Faire product or set on product creation",
        )

        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "The resolved allowSalesWhenOutOfStock value",
        )

        val VARIANT_AGREEMENT = enumLabel<VariantAgreement>(
            name = "variants",
            description = "Whether some variants continue selling while others do not",
        )

        val HAS_UNKNOWN_POLICY = booleanLabel(
            name = "has_unknown_policy",
            description = "Whether any variant has no persisted inventory policy",
        )
    }
}

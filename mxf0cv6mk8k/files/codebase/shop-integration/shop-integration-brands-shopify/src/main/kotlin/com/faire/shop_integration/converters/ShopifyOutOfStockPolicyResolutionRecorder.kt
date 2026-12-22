package com.faire.shop_integration.converters

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Labels
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Outcome
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Path
import com.faire.shop_integration.converters.ShopifyProductOutOfStockPolicyResolver.VariantAgreement

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

internal object ShopifyOutOfStockPolicyResolutionRecorder {
    fun recordOutOfStockPolicyResolution(path: Path, resolution: OutOfStockPolicyResolution) {
        val optionSellsWhenOutOfStock = resolution.optionSellsWhenOutOfStock
        val sellsWhenOutOfStock = resolution.allowSalesWhenOutOfStock
        val variantAgreement = ShopifyProductOutOfStockPolicyResolver.resolveVariantAgreement(optionSellsWhenOutOfStock)

        ShopifyOutOfStockPolicyResolutionMetric.increment(
            Labels.PATH withValue path,
            Labels.OUTCOME withValue if (sellsWhenOutOfStock) Outcome.CONTINUE else Outcome.DENY,
            Labels.VARIANT_AGREEMENT withValue variantAgreement,
            Labels.HAS_UNKNOWN_POLICY withValue optionSellsWhenOutOfStock.any { it == null },
        )

        if (variantAgreement == VariantAgreement.DISAGREE) {
            logger.info(
                "Shopify variant inventory policies disagree on $path for brand ${resolution.brandToken}, " +
                    "${resolution.productIdentifier}: " +
                    "continue=${optionSellsWhenOutOfStock.count { it == true }}, " +
                    "deny=${optionSellsWhenOutOfStock.count { it == false }}, " +
                    "unknown=${optionSellsWhenOutOfStock.count { it == null }}, " +
                    "resolved allowSalesWhenOutOfStock=$sellsWhenOutOfStock",
            )
        }
    }
}

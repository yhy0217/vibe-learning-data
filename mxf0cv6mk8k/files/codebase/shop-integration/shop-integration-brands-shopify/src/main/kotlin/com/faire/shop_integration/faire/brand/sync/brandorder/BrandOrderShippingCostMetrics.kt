package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededEnteredMetric
import com.faire.shop_integration.faire.brand.sync.brandorder.metrics.ShippingCostNeededLeftMetric
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandOrderShippingCostMetrics @Inject constructor(private val settings: Settings) {
    fun recordTransition(
        session: WriteSession,
        dbMatch: DbFaireBrandOrderMatch,
        previouslyNeeded: Boolean,
        currentlyNeeded: Boolean,
        how: ShippingCostNeededLeftMetric.How,
    ) {
        if (previouslyNeeded == currentlyNeeded ||
            !settings.get(dbMatch.brand_link.faire_brand.token, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)
        ) {
            return
        }
        session.addPostCommitTask {
            if (currentlyNeeded) {
                ShippingCostNeededEnteredMetric.increment()
            } else {
                ShippingCostNeededLeftMetric.increment(ShippingCostNeededLeftMetric.Labels.HOW withValue how)
            }
        }
    }
}

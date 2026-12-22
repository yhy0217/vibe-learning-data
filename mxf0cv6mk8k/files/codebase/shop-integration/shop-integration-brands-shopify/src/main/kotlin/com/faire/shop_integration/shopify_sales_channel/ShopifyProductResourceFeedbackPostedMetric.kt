package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import java.time.Duration

private val TEN_MINUTES = Duration.ofMinutes(10L)
private val ONE_HOUR = Duration.ofHours(1L)
private val ONE_DAY = Duration.ofDays(1L)
private val SEVEN_DAYS = Duration.ofDays(7L)

/**
 * Counts the product resource feedback posts [PostShopifyProductResourceFeedbackJobHandler] sends to Shopify, split by
 * the feedback state and by how stale the Shopify product version was at the time.
 *
 * A post whose [Labels.RESOURCE_AGE] exceeds [TEN_MINUTES] cannot have had a new `resource_updated_at` since the
 * previous post for the same product, because that is the debounce window of
 * [TriggerPostShopifyProductResourceFeedbackJobHandler]. Those buckets are therefore the ceiling on what comparing
 * against the previously posted feedback could suppress.
 */
internal object ShopifyProductResourceFeedbackPostedMetric :
    LongCounterMetric<ShopifyProductResourceFeedbackPostedMetric>(
        MetricDefinition(
            name = "faire.shopify.product_resource_feedback.post",
            description = "Product resource feedback posts sent to Shopify, by feedback state and by how long ago " +
                "the Shopify product was last updated",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT,
            labels = listOf(Labels.FEEDBACK_STATE, Labels.RESOURCE_AGE),
        ),
    ) {
    object Labels : MetricLabels<ShopifyProductResourceFeedbackPostedMetric>() {
        val FEEDBACK_STATE = enumLabel<FeedbackState>("feedback_state")
        val RESOURCE_AGE = stringLabel("resource_age")
    }

    enum class FeedbackState {
        SUCCESS,
        REQUIRES_ACTION,
    }

    enum class ResourceAge(val label: String) {
        UNDER_TEN_MINUTES("lt_10m"),
        TEN_MINUTES_TO_ONE_HOUR("10m_1h"),
        ONE_HOUR_TO_ONE_DAY("1h_24h"),
        ONE_DAY_TO_SEVEN_DAYS("1d_7d"),
        OVER_SEVEN_DAYS("gt_7d"),
        ;

        companion object {
            fun of(resourceAge: Duration): ResourceAge = when {
                resourceAge < TEN_MINUTES -> UNDER_TEN_MINUTES
                resourceAge < ONE_HOUR -> TEN_MINUTES_TO_ONE_HOUR
                resourceAge < ONE_DAY -> ONE_HOUR_TO_ONE_DAY
                resourceAge < SEVEN_DAYS -> ONE_DAY_TO_SEVEN_DAYS
                else -> OVER_SEVEN_DAYS
            }
        }
    }
}

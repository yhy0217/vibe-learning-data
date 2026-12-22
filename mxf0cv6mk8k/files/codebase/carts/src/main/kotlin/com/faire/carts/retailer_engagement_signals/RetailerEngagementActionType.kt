package com.faire.carts.retailer_engagement_signals

/**
 * Mirrors the `action_type` values produced by the `retailer_engagement_signals` Dynamo table
 * (built by the `retailer_engagement_signals` DAG in the datascience repo).
 */
internal enum class RetailerEngagementActionType(val dynamoValue: String) {
    PRODUCT_VIEW("product_view"),
    BRAND_VIEW("brand_view"),
    BRAND_SEARCH("brand_search"),
    ;

    companion object {
        fun fromDynamoValue(value: String): RetailerEngagementActionType? {
            return entries.firstOrNull { it.dynamoValue == value }
        }
    }
}

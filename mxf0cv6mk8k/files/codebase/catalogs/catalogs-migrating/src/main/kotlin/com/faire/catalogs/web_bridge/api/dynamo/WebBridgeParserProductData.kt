package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.proto.data.FaireMoney
import com.faire.proto.rfc3339.Timestamp

data class WebBridgeParserProductData(
    val pageUrl: String,
    val url: String,
    val title: String,
    val description: String?,
    val categories: List<String>,
    val imageUrls: List<String>,
    val price: FaireMoney?,
    val inStock: Boolean?,
    val sku: String?,
    val options: List<WebBridgeParserProductOptionData>,
    val sortKey: String,
    val canonicalCrawlToken: String?,
    val bestSellerOrNewProduct: Boolean?,
    val isCanonical: Boolean,
    val isActive: Boolean = true,
    val isEligibleProductListing: Boolean = true,
    val heroImageUrl: String? = null,
    val productOptionOrder: Int? = null,
    val rtlShouldBeVisible: Boolean? = null,
    val rtlRanking: Int? = null,
    val rtlIsInitialRtl: Boolean? = null,
    val rtlCrawlSequenceNumber: Int? = null,
    val rtlIsFinalized: Boolean? = null,
    val rtlFreezeAt: Timestamp? = null,
    // Parser-assigned relevance priority tier.
    val relevancePriority: WebBridgeRelevancePriority? = null,
    // Parser-assigned relevance cluster identifier.
    val relevanceCluster: String? = null,
    // Parser run token that produced this row.
    val runToken: String? = null,
    // First time the page was scraped by the parser pipeline.
    val firstScrapedAt: Timestamp? = null,
) {
    fun canBeImported(): Boolean =
        isCanonical && isActive && isEligibleProductListing
}

data class WebBridgeParserProductOptionData(
    val name: String,
    val value: String,
)

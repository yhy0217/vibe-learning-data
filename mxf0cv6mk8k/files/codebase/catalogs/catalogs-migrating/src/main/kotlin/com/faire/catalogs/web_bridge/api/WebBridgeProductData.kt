package com.faire.catalogs.web_bridge.api

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeEntityResolutionData
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeParserProductData
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeParserProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.FaireMoney
import com.faire.proto.rfc3339.Timestamp

/**
 * Combined product data for ES indexing, representing one product option.
 *
 * This unified data class combines fields from both parser output and entity resolution.
 * It serves as an abstraction layer that allows the ES indexing to work with either:
 * - Current: Two separate DynamoDB tables (parser + entity resolution) joined together
 * - Future: A single unified table containing all fields
 *
 * Each instance represents one product OPTION (not product), identified by [pageOptionToken].
 */
data class WebBridgeProductData(
    // Identity
    val brandToken: Token<BRAND>,
    val pageOptionToken: String,
    val pageToken: String,

    // Parser fields - product info
    val url: String,
    val title: String,
    val description: String?,
    val categories: List<String>,
    val imageUrls: List<String>,
    val price: FaireMoney?,
    val sku: String?,
    val inStock: Boolean?,
    val options: List<WebBridgeParserProductOptionData>,
    val canonicalCrawlToken: String?,
    val isCanonical: Boolean,
    val isActive: Boolean,
    val isEligibleProductListing: Boolean,
    val heroImageUrl: String?,
    val productOptionOrder: Int?,
    val bestSellerOrNewProduct: Boolean?,

    // RTL fields
    val rtlShouldBeVisible: Boolean?,
    val rtlRanking: Int?,
    val rtlIsInitialRtl: Boolean?,
    val rtlCrawlSequenceNumber: Int?,
    val rtlIsFinalized: Boolean?,
    val rtlFreezeAt: Timestamp?,

    // Entity Resolution fields
    val hasSameProduct: Boolean?,
    val isMatch: Boolean?,
    val faireProductToken: String?,
    val faireProductOptionToken: String?,
    val confidenceScore: Double?,
    val similarityScore: Double?,
    val edgeCaseTag: List<String>?,
    val imageError: Boolean?,
    val entityResolutionCreatedAt: Timestamp?,

    // Relevance fields produced by the parser pipeline
    val relevancePriority: WebBridgeRelevancePriority? = null,
    val relevanceCluster: String? = null,
    val runToken: String? = null,

    // First time the page was scraped by the parser pipeline.
    val firstScrapedAt: Timestamp? = null,
) {
    /**
     * Returns true if this product option can be imported.
     */
    fun canBeImported(): Boolean =
        isCanonical && isActive && isEligibleProductListing && isMatch == false

    companion object {
        /**
         * Creates a [WebBridgeProductData] by combining parser data and optional entity resolution data.
         * This is the current approach using two separate DynamoDB tables.
         */
        fun from(
            brandToken: Token<BRAND>,
            parserData: WebBridgeParserProductData,
            entityResolution: WebBridgeEntityResolutionData?,
        ): WebBridgeProductData {
            return WebBridgeProductData(
                brandToken = brandToken,
                pageOptionToken = parserData.sortKey,
                pageToken = parserData.pageUrl,
                url = parserData.url,
                title = parserData.title,
                description = parserData.description,
                categories = parserData.categories,
                imageUrls = parserData.imageUrls,
                price = parserData.price,
                sku = parserData.sku,
                inStock = parserData.inStock,
                options = parserData.options,
                canonicalCrawlToken = parserData.canonicalCrawlToken,
                isCanonical = parserData.isCanonical,
                isActive = parserData.isActive,
                isEligibleProductListing = parserData.isEligibleProductListing,
                heroImageUrl = parserData.heroImageUrl,
                productOptionOrder = parserData.productOptionOrder,
                bestSellerOrNewProduct = parserData.bestSellerOrNewProduct,
                rtlShouldBeVisible = parserData.rtlShouldBeVisible,
                rtlRanking = parserData.rtlRanking,
                rtlIsInitialRtl = parserData.rtlIsInitialRtl,
                rtlCrawlSequenceNumber = parserData.rtlCrawlSequenceNumber,
                rtlIsFinalized = parserData.rtlIsFinalized,
                rtlFreezeAt = parserData.rtlFreezeAt,
                hasSameProduct = entityResolution?.hasSameProduct,
                isMatch = entityResolution?.isMatch,
                faireProductToken = entityResolution?.faireProductToken,
                faireProductOptionToken = entityResolution?.faireProductOptionToken,
                confidenceScore = entityResolution?.confidenceScore,
                similarityScore = entityResolution?.similarityScore,
                edgeCaseTag = entityResolution?.edgeCaseTag,
                imageError = entityResolution?.imageError,
                entityResolutionCreatedAt = entityResolution?.createdAt,
                relevancePriority = parserData.relevancePriority,
                relevanceCluster = parserData.relevanceCluster,
                runToken = parserData.runToken,
                firstScrapedAt = parserData.firstScrapedAt,
            )
        }
    }
}

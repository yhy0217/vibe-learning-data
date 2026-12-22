package com.faire.catalogs.web_bridge.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import org.joda.time.DateTime

/**
 * Provider interface for fetching combined web bridge product data for ES indexing.
 *
 * This abstraction allows the ES sync layer to work with different data sources:
 * - Current: [JoiningWebBridgeProductDataProvider] joins parser + entity resolution DynamoDB tables
 * - Future: A single unified table implementation with direct mapping
 *
 * Each product data item represents one product OPTION (not product).
 */
interface WebBridgeProductDataProvider {
    /**
     * Gets all product data for a brand, optionally filtered by crawl token or entity resolution age.
     *
     * @param brandToken The brand to fetch products for
     * @param canonicalCrawlToken Optional filter to only include products from a specific crawl run
     * @param entityResolutionCreatedAfter Optional cutoff to only include entity resolution data
     *   created after this time. Uses a GSI on the entity resolution table for efficient querying.
     * @return List of combined product data, one per product option
     */
    fun getProductsForBrand(
        brandToken: Token<BRAND>,
        canonicalCrawlToken: String? = null,
        entityResolutionCreatedAfter: DateTime? = null,
    ): List<WebBridgeProductData>

    /**
     * Gets product data for specific page option tokens.
     *
     * @param brandToken The brand the products belong to
     * @param pageOptionTokens The page option tokens to fetch
     * @return List of combined product data for the requested tokens
     */
    fun getProductsByPageOptionTokens(
        brandToken: Token<BRAND>,
        pageOptionTokens: List<String>,
    ): List<WebBridgeProductData>
}

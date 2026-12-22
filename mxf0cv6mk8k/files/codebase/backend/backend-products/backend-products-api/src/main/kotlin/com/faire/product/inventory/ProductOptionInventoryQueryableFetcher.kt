// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.ProductOptionInventoryQuantities

/**
 * Interface for querying product option inventory quantities.
 *
 * This interface provides methods to retrieve inventory information for product options
 * either by their tokens or SKUs.
 */
interface ProductOptionInventoryQueryableFetcher {
    /**
     * Retrieves inventory quantities for a set of product option tokens.
     *
     * @param brandToken The brand token for authorization
     * @param productOptionTokens Set of product option tokens to query
     * @return Map of product option tokens to their inventory quantities
     */
    fun getForProductOptionTokens(
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionInventoryQuantities>

    /**
     * Retrieves inventory quantities for a set of SKUs.
     *
     * @param brandToken The brand token for authorization
     * @param skus Set of SKUs to query
     * @return Map of SKUs to their inventory quantities
     */
    fun getForProductOptionSkus(
        brandToken: Token<BRAND>,
        skus: Set<String>,
    ): Map<String, ProductOptionInventoryQuantities>
}

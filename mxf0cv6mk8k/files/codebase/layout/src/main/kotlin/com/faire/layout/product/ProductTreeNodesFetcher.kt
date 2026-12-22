package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType

/**
 * Interface for fetching category tree node path identifiers for a given product.
 * This allows different implementations for backend-layout vs layout modules.
 */
internal interface ProductTreeNodesFetcher {
    /**
     * Fetch path identifiers for category tree nodes associated with the given product token.
     *
     * @param productToken the product token to fetch tree nodes for
     * @param treeLevel the level of the category tree to fetch nodes from
     * @return list of path identifiers for the category tree nodes
     */
    fun fetchTreeNodePathIdentifiers(
        productToken: Token<TokenType.PRODUCT>,
        treeLevel: Int,
    ): List<String>
}

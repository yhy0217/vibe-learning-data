@file:TagProductArea(ProductArea.INTERNAL_API_INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared request-shape validator for InternalGetCommittedInventoryLevels.
 *
 * Mirrors [InternalResetOnHandInventoryLevelsRequestValidator]: it is used by both the real catalogs action
 * and catalogs-owned fake clients so request validation stays in one place and fake behavior remains
 * high-fidelity.
 */
@Singleton
class InternalGetCommittedInventoryLevelsRequestValidator @Inject constructor() {
    /**
     * Validates request shape and returns the tokens to read.
     *
     * Duplicates collapse into the returned set rather than failing the request: a repeated token asks for
     * the same value twice, which is answerable.
     */
    fun validateRequestMetadata(
        request: InternalGetCommittedInventoryLevelsRequest,
    ): Set<Token<PRODUCT_OPTION>> {
        requireRequestNotNullOrEmpty(request.productOptionTokens) { "productOptionTokens must not be empty" }

        requireRequest(request.productOptionTokens.size <= MAX_PRODUCT_OPTIONS) {
            "productOptionTokens must contain at most $MAX_PRODUCT_OPTIONS tokens, " +
                "got ${request.productOptionTokens.size}"
        }

        return request.productOptionTokens.mapTo(mutableSetOf()) { it.toValidatedToken<PRODUCT_OPTION>() }
    }

    companion object {
        /**
         * Matches the chunk size `ProductOptionInventoryUnitQueries.listFromProductOptionTokens` reads in, so
         * a request at the cap costs one query rather than a caller-controlled number of them.
         *
         * Oversized requests are rejected rather than split across calls, so that a caller batching too
         * coarsely finds out immediately instead of paying for a hidden fan-out.
         */
        const val MAX_PRODUCT_OPTIONS = 1000
    }
}

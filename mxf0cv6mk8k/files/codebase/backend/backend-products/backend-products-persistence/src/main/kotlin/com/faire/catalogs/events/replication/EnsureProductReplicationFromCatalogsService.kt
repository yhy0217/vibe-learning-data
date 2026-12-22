package com.faire.catalogs.events.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Enables forcing replication for products and options. This is needed for cases where missing replicated data is not
 * acceptable.
 */
interface EnsureProductReplicationFromCatalogsService {
    /**
     * Ensures products and all related options, including soft-deleted options, are synchronously replicated when only
     * product tokens are available.
     */
    fun checkAndForceProductsAndOptionsReplication(productTokens: Set<Token<PRODUCT>>)

    /**
     * Checks if the product options and associated products are replicated to the local database. If not, it fetches
     * them. This method throws if replication fails.
     *
     * @param productOptionTokens The product option tokens to fetch.
     *
     * @see checkAndAttemptProductOptionsReplication
     */
    fun checkAndForceProductOptionsReplication(productOptionTokens: Set<Token<PRODUCT_OPTION>>)

    /**
     * Checks if the product options and associated products are replicated to the local database. If not, it fetches
     * them. If fetching fails, continues.
     *
     * @param productOptionTokens The product option tokens to fetch.
     *
     * @see checkAndForceProductOptionsReplication
     */
    fun checkAndAttemptProductOptionsReplication(productOptionTokens: Set<Token<PRODUCT_OPTION>>)

    /**
     * Checks if the products are replicated to the local database. If not, it fetches them. If fetching the missing
     * products fails, throws.
     *
     * @param productTokens The product tokens to fetch.
     *
     * @see checkAndAttemptProductsReplication
     */
    fun checkAndForceProductsReplication(productTokens: Set<Token<PRODUCT>>)

    /**
     * Checks if the products are replicated to the local database. If not, it fetches them. If fetching fails, continues.
     *
     * @param productTokens The product tokens to fetch.
     *
     * @see checkAndForceProductsReplication
     */
    fun checkAndAttemptProductsReplication(productTokens: Set<Token<PRODUCT>>)
}

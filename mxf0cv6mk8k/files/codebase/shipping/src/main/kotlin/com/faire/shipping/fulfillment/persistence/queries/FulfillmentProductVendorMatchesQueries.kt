package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatchesTable
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

private const val QUERY_BATCH_SIZE = 100

object FulfillmentProductVendorMatchesQueries :
    EntityWithTokenQueries<DbFulfillmentProductVendorMatches, FULFILLMENT_PRODUCT_VENDOR_MATCHES>(
        DbFulfillmentProductVendorMatches::class.java,
    ) {
    fun listByProductTokens(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        productTokens: List<Token<PRODUCT>>,
        includePrepacks: Boolean = false,
    ): List<DbFulfillmentProductVendorMatches> {
        return session.createYawnCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
            addEq(table.fulfillmentVendor, fulfillmentVendor)
            addIn(table.productToken, productTokens)
            addEq(table.isDeleted, false)
            if (!includePrepacks) {
                addIsNull(table.prepackRecipe)
            }
        }.list()
    }

    fun singleOrNullByProductAndOption(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
        fulfillmentVendor: FulfillmentVendor,
    ): DbFulfillmentProductVendorMatches? {
        return session.createYawnCriteria(DbFulfillmentProductVendorMatchesTable) { match ->
            addEq(match.fulfillmentVendor, fulfillmentVendor)
            addEq(match.productToken, productToken)
            addEq(match.isDeleted, false)
            addIsNull(match.prepackRecipe)
            if (productOptionToken != null) {
                addEq(match.productOptionToken, productOptionToken)
            } else {
                addIsNull(match.productOptionToken)
            }
        }.uniqueResult()
    }

    fun findTokensByProductOptionTokensAndVendor(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        fulfillmentVendor: FulfillmentVendor,
    ): Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { match ->
            addIn(match.productOptionToken, productOptionTokens)
            addEq(match.fulfillmentVendor, fulfillmentVendor)
            addEq(match.isDeleted, false)
            project(YawnProjections.pair(match.productOptionToken, match.token))
        }.list().associate {
            it.first!! to it.second // SAFETY: The product option token must be non-null due to the `addIn` above.
        }
    }

    /**
     * Returns the given fulfillment vendor's product ID for the given product token, or null if no match exists.
     */
    fun findVendorProductIdByTokenAndVendor(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        fulfillmentVendor: FulfillmentVendor,
    ): String? {
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { match ->
            addEq(match.fulfillmentVendor, fulfillmentVendor)
            addEq(match.productToken, productToken)
            addEq(match.isDeleted, false)
            addIsNull(match.productOptionToken) // Ensure we only get product-level matches.
            addIsNull(match.prepackRecipe)
            project(match.vendorProductId)
        }.uniqueResult()
    }

    fun findVendorIdsByProductOptionTokensAndVendor(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        fulfillmentVendor: FulfillmentVendor,
    ): Map<Token<PRODUCT_OPTION>, String> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { match ->
            addIn(match.productOptionToken, productOptionTokens)
            addEq(match.fulfillmentVendor, fulfillmentVendor)
            addEq(match.isDeleted, false)
            project(YawnProjections.pair(match.productOptionToken, match.vendorProductId))
        }.list().associate {
            it.first!! to it.second // SAFETY: The product option token must be non-null due to the `addIn` above.
        }
    }

    /**
     * Returns the vendor inventory ID for each of the given product option tokens (used to resolve the on-hand of a
     * bundle's Faire-product components). Option tokens without a match are omitted.
     */
    fun findVendorInventoryIdsByProductOptionTokensAndVendor(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        fulfillmentVendor: FulfillmentVendor,
    ): Map<Token<PRODUCT_OPTION>, String> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { match ->
            addIn(match.productOptionToken, productOptionTokens)
            addEq(match.fulfillmentVendor, fulfillmentVendor)
            addEq(match.isDeleted, false)
            project(YawnProjections.pair(match.productOptionToken, match.vendorInventoryId))
        }.list().associate {
            it.first!! to it.second
        }
    }

    fun existsByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
            addEq(table.productToken, productToken)
            addEq(table.isDeleted, false)
            addIsNull(table.prepackRecipe)
        }.exists()
    }

    /**
     * Returns the set of product tokens from the input set that have an existing match with the given fulfillment vendor.
     */
    fun existsByProductTokens(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        productTokens: List<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
            addEq(table.fulfillmentVendor, fulfillmentVendor)
            addIn(table.productToken, productTokens)
            addEq(table.isDeleted, false)
            addIsNull(table.prepackRecipe)
            project(table.productToken)
        }.set()
    }

    fun findPrepackMatchesByProductTokens(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        productTokens: Collection<Token<PRODUCT>>,
        includeDeleted: Boolean = false,
    ): List<DbFulfillmentProductVendorMatches> {
        if (productTokens.isEmpty()) {
            return listOf()
        }
        return productTokens.chunked(QUERY_BATCH_SIZE).flatMap { batch ->
            session.createYawnCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
                addEq(table.fulfillmentVendor, fulfillmentVendor)
                addIn(table.productToken, batch)
                addIsNotNull(table.prepackRecipe)
                if (!includeDeleted) {
                    addEq(table.isDeleted, false)
                }
            }.list()
        }
    }

    fun findPrepackRecipesIncludingDeletedByVendorMatchTokens(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        vendorMatchTokens: Collection<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, PrepackRecipe> {
        if (vendorMatchTokens.isEmpty()) {
            return mapOf()
        }
        val vendorMatchRecipePairs = vendorMatchTokens.chunked(QUERY_BATCH_SIZE).flatMap { vendorMatchTokenBatch ->
            session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { match ->
                addEq(match.fulfillmentVendor, fulfillmentVendor)
                addIn(match.token, vendorMatchTokenBatch)
                addIsNotNull(match.prepackRecipe)
                project(YawnProjections.pair(match.token, match.prepackRecipe))
            }.list()
        }
        return vendorMatchRecipePairs.associate { (token, recipe) -> checkNotNull(token) to checkNotNull(recipe) }
    }

    /**
     * Returns a projection of all product-vendor matches for the given vendor inventory IDs.
     *
     * This is used to look up Faire product/option tokens from ShipBob inventory IDs during inventory sync.
     */
    fun findByVendorInventoryIds(
        session: ReadSession,
        vendorInventoryIds: Set<String>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<ProductVendorMatch> {
        if (vendorInventoryIds.isEmpty()) {
            return listOf()
        }
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
            addEq(table.fulfillmentVendor, fulfillmentVendor)
            addIn(table.vendorInventoryId, vendorInventoryIds)
            addEq(table.isDeleted, false)
            project(
                ProductVendorMatchProjection.create(
                    vendorInventoryId = table.vendorInventoryId,
                    productToken = table.productToken,
                    productOptionToken = table.productOptionToken,
                    token = table.token,
                    prepackRecipe = table.prepackRecipe,
                ),
            )
        }.list()
    }

    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<ProductVendorMatch> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnProjectedCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
            addEq(table.fulfillmentVendor, fulfillmentVendor)
            addIn(table.productOptionToken, productOptionTokens)
            addEq(table.isDeleted, false)
            project(
                ProductVendorMatchProjection.create(
                    vendorInventoryId = table.vendorInventoryId,
                    productToken = table.productToken,
                    productOptionToken = table.productOptionToken,
                    token = table.token,
                    prepackRecipe = table.prepackRecipe,
                ),
            )
        }.list()
    }

    /**
     * Like [findByVendorInventoryIds] but returns the managed entities (not a projection) so callers can soft-delete
     * them.
     */
    fun findEntitiesByVendorInventoryIds(
        session: ReadSession,
        vendorInventoryIds: Set<String>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<DbFulfillmentProductVendorMatches> {
        if (vendorInventoryIds.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbFulfillmentProductVendorMatchesTable) { table ->
            addEq(table.fulfillmentVendor, fulfillmentVendor)
            addIn(table.vendorInventoryId, vendorInventoryIds)
            addEq(table.isDeleted, false)
        }.list()
    }
}

/**
 * Projection data class for product-vendor match lookups during inventory sync.
 */
@YawnProjection
data class ProductVendorMatch(
    val vendorInventoryId: String,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val prepackRecipe: PrepackRecipe? = null,
)

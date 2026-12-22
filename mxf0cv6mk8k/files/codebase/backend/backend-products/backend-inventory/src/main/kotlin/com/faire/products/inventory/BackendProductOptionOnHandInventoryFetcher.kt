// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.product.ProductOptionQueries
import com.faire.product.ProductQueries
import com.faire.product.inventory.InventoryLocationQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

@Singleton
internal class BackendProductOptionOnHandInventoryFetcher @Inject constructor(
    private val transactor: Transactor,
    private val inventoryServiceRouter: BackendInventoryServiceRouter,
) : ProductOptionOnHandInventoryFetcher {
    /**
     * Caps how many product tokens go into a single query's IN clause.
     */
    @VisibleForTesting
    internal var productTokensChunkSize = ProductQueries.maxNumbersOfTokensPerQuery()

    @VisibleForTesting
    internal var pageSize = ProductOptionQueries.maxNumbersOfTokensPerQuery() * 5

    override fun getByProductTokens(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<OptionInventoryKey, InventoryQuantity> {
        return readOnHands(brandToken, productTokens, inventoryLocationToken = null)
    }

    override fun getByProductTokensPerLocation(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): List<LocationOnHandInventoryQuantities> {
        val managedByByLocationToken = transactor.callReplicaReadOnly { session ->
            InventoryLocationQueries.findByBrandToken(session = session, brandToken = brandToken)
                .associate { location -> location.token to location.managedBy }
        }
        require(managedByByLocationToken.isNotEmpty()) {
            "Expected an inventory location for $brandToken"
        }
        return managedByByLocationToken.map { (locationToken, managedBy) ->
            LocationOnHandInventoryQuantities(
                managedBy = managedBy,
                onHandsByOption = readOnHands(brandToken, productTokens, locationToken),
            )
        }
    }

    private fun readOnHands(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Map<OptionInventoryKey, InventoryQuantity> {
        return productTokens.chunked(productTokensChunkSize)
            .flatMap { productTokensChunk ->
                readPagesForChunk(brandToken, productTokensChunk.toSet(), inventoryLocationToken)
            }
            .associate { row -> row.inventoryKey to row.onHand }
    }

    private fun readPagesForChunk(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Sequence<BackendOptionOnHandInventoryQuantityRow> = sequence {
        var after: OptionInventoryKey? = null
        do {
            val page = transactor.callReplicaReadOnly { session ->
                inventoryServiceRouter.getOnHandQuantitiesForBrandProductsPaginatedInSession(
                    session = session,
                    brandToken = brandToken,
                    productTokens = productTokens,
                    inventoryLocationToken = inventoryLocationToken,
                    limit = pageSize,
                    after = after,
                )
            }
            yieldAll(page)
            after = page.lastOrNull()?.inventoryKey
        } while (page.size == pageSize)
    }
}

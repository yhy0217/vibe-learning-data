// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.product.ProductOptionQueries
import com.faire.product.ProductQueries
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

@Singleton
class BackendProductOptionAvailableInventoryFetcherDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val owningBrandCache: OwningBrandCache,
    private val backendCombinedInventoryQuantityReader: BackendCombinedInventoryQuantityReader,
) : ProductOptionAvailableInventoryFetcher.DataLoader {

    @VisibleForTesting
    override var productOptionsChunkSize: Int = ProductOptionQueries.maxNumbersOfTokensPerQuery() * 5

    override fun getInventoryInfoInSession(
        session: ReadSession,
        keys: Set<OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryInformation> {
        val inventoryKeysByOption = keys
            // Some callers pass pre-pack tokens as option keys, which the catalogs owning-brand lookup rejects.
            .filter { it.optionToken.id.isValidTokenOf(PRODUCT_OPTION, ignoreLength = true) }
            .associateBy { it.optionToken }
        if (inventoryKeysByOption.isEmpty()) {
            return mapOf()
        }
        val existingOptionTokens = owningBrandCache.getOwningBrandForOptions(inventoryKeysByOption.keys).keys

        return backendCombinedInventoryQuantityReader
            .getCombinedAvailableInventoryInfoInSession(session, existingOptionTokens)
            .mapKeys { (optionToken, _) -> inventoryKeysByOption.getValue(optionToken) }
    }

    override fun getProductOptionsForProducts(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>> {
        return transactor.callReplicaReadOnly { session ->
            ProductQueries.getProductOptionTokensForProducts(session, productTokens)
        }
    }
}

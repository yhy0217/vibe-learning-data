package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.product.ProductsCache
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

@Singleton
internal class CatalogsProductOptionAvailableInventoryFetcherDataLoader @Inject internal constructor(
    private val productsCache: ProductsCache,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) : ProductOptionAvailableInventoryFetcher.DataLoader {
    /**
     * Defines the chunk size used for querying.
     */
    @VisibleForTesting
    override var productOptionsChunkSize = ProductOptionAvailableInventoryUnitQueries.maxNumbersOfTokensPerQuery() * 5

    override fun getProductOptionsForProducts(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>> {
        return productsCache.getOptionTokensByProduct(productTokens)
    }

    override fun getInventoryInfoInSession(
        session: ReadSession,
        keys: Set<OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryInformation> {
        val inventoryKeysByOption = keys.associateBy { it.optionToken }
        return combinedInventoryQuantityReader
            .getCombinedAvailableInventoryInfoInSession(session, inventoryKeysByOption.keys)
            .mapKeys { (optionToken, _) -> inventoryKeysByOption.getValue(optionToken) }
    }
}

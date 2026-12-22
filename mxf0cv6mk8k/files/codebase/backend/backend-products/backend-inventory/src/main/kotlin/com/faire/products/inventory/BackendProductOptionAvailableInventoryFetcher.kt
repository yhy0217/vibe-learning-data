// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Backend implementation of ProductOptionAvailableInventoryFetcher.
 * This provides the same functionality as the catalogs implementation but uses backend-specific data loading.
 */
@Singleton
class BackendProductOptionAvailableInventoryFetcher @Inject internal constructor(
    private val transactor: Transactor,
    private val orderingProductInventoryCache: OrderingProductInventoryCache,
    private val dataLoader: ProductOptionAvailableInventoryFetcher.DataLoader,
) : ProductOptionAvailableInventoryFetcher {
    /**
     * Fetches the available units for the [keys] requested. If not known, no value is returned.
     */
    override fun getAvailableUnits(keys: Set<OptionInventoryKey>): Map<OptionInventoryKey, InventoryQuantity> {
        return getInventoryInformation(keys).mapValues { (_, v) -> v.availableQuantity }
    }

    /**
     * Fetches the [InventoryInformation] for the [keys] requested. If not known, no value is returned.
     */
    override fun getInventoryInformation(keys: Set<OptionInventoryKey>): Map<OptionInventoryKey, InventoryInformation> {
        if (keys.isEmpty()) return mapOf()

        val inventoryKeysByOption = keys.associateBy { it.optionToken }

        val cacheResults = readFromCache(keys, inventoryKeysByOption)

        val remainingOptions = keys - cacheResults.keys
        val rdsResults = getInventoryInformationRds(remainingOptions)

        updateCacheFromRds(rdsResults)

        return cacheResults + rdsResults
    }

    /**
     * Get the available units for the product options per product.
     *
     * **Note**: This can cause fetching of many thousands of values. This should be used with caution.
     */
    override fun getAvailableUnitsForProducts(
        products: Set<Token<PRODUCT>>,
    ): Map<OptionInventoryKey, InventoryQuantity> {
        if (products.isEmpty()) return mapOf()

        val productOptionsByProduct = dataLoader.getProductOptionsForProducts(products)

        val requiredInventoryKeysForProducts = productOptionsByProduct.asSequence()
            .flatMap { (product, options) -> options.asSequence().map { OptionInventoryKey(product, it) } }
            .toSet()

        return getAvailableUnits(requiredInventoryKeysForProducts)
    }

    /**
     * Fetches the available units for the [keys] requested. If not known, no value is returned.
     */
    override fun getAvailableUnitsInSession(
        session: ReadSession,
        keys: Set<OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryQuantity> {
        return dataLoader.getInventoryInfoInSession(session, keys).mapValues { (_, info) -> info.availableQuantity }
    }

    private fun getInventoryInformationRds(
        keys: Set<OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryInformation> {
        if (keys.isEmpty()) return mapOf()

        return keys.asSequence()
            .chunked(dataLoader.productOptionsChunkSize) { txnChunk ->
                transactor.callPrimaryReadOnly { session ->
                    dataLoader.getInventoryInfoInSession(session, txnChunk.toSet())
                }
            }
            .flatMap { it.entries }
            .associate { it.toPair() }
    }

    private fun readFromCache(
        keys: Set<OptionInventoryKey>,
        inventoryKeysByOption: Map<Token<PRODUCT_OPTION>, OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryInformation> {
        if (keys.isEmpty()) return mapOf()
        return orderingProductInventoryCache.readCacheValues(inventoryKeysByOption.keys).entries.associate { (k, v) ->
            inventoryKeysByOption.getValue(k) to v
        }
    }

    private fun updateCacheFromRds(rdsResults: Map<OptionInventoryKey, InventoryInformation>) {
        for ((k, v) in rdsResults) {
            orderingProductInventoryCache.setCacheValue(k.optionToken, v)
        }
    }
}

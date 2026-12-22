@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.inventory.api.BrandManagedInventoryLocationReader
import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BulkExportInventoryReader @Inject constructor(
    private val transactor: Transactor,
    private val inventoryQuantityReader: InventoryQuantityReader,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
    private val brandManagedInventoryLocationReader: BrandManagedInventoryLocationReader,
    private val owningBrandCache: OwningBrandCache,
) {
    /**
     * Available units summed across all of the brand's inventory locations, including Faire managed ones, matching
     * what retailers can buy.
     */
    fun getCombinedAvailableUnits(products: Collection<Product>): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        return readAvailableUnits(products) { session, productOptionTokens ->
            combinedInventoryQuantityReader.getCombinedQuantitiesInSession(session, productOptionTokens)
        }
    }

    /**
     * Available units at [brandToken]'s BRAND-managed location only, for brands that read inventory from locations.
     */
    fun getBrandLocationAvailableUnits(
        brandToken: Token<BRAND>,
        products: Collection<Product>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        return readAvailableUnits(products) { session, productOptionTokens ->
            inventoryQuantityReader.getQuantitiesInSession(
                session = session,
                productOptionTokens = productOptionTokens,
                inventoryLocationToken = brandManagedInventoryLocationReader.findBrandManagedLocationTokenInSession(
                    session = session,
                    brandToken = brandToken,
                ),
            )
        }
    }

    private fun readAvailableUnits(
        products: Collection<Product>,
        read: (ReadSession, Set<Token<PRODUCT_OPTION>>) -> Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val requestedProductOptionTokens = products.asSequence()
            .flatMap { it.options }
            .mapNotNullTo(mutableSetOf()) { it.token?.toToken<PRODUCT_OPTION>() }
        val productOptionTokens = owningBrandCache.getOwningBrandForOptions(requestedProductOptionTokens).keys
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }

        val quantitiesByOptionToken = transactor.callReplicaReadOnly { session -> read(session, productOptionTokens) }
        return quantitiesByOptionToken.mapValues { (_, quantities) -> quantities.available }
    }
}

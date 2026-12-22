package com.faire.catalogs.prepack.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.persistence.ReadSession
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogPrepackSellabilityResolver @Inject constructor(
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) {
    fun isSellable(session: ReadSession, prePack: DbCatalogProductCollection): Boolean {
        val activeItems = prePack.getActiveItems()
        val quantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = activeItems.mapNotNullTo(mutableSetOf()) { it.productOptionToken },
        )
        val allowSalesWhenOutOfStock = activeItems.firstOrNull()
            ?.productOption
            ?.product
            ?.brandAvailability
            ?.allowSalesWhenOutOfStock == true

        return PrepackSellabilityResolver.isSellable(
            items = activeItems.map { item ->
                val available = quantitiesByOption[item.productOptionToken]?.available
                PrepackSellabilityResolver.Item(
                    availableUnits = (available as? InventoryQuantity.Quantity)?.quantity,
                    quantityPerPack = item.quantity,
                )
            },
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        )
    }
}

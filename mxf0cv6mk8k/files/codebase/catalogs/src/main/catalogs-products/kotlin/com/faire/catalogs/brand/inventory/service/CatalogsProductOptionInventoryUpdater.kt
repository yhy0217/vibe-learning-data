package com.faire.catalogs.brand.inventory.service

import com.faire.catalogs.inventory.api.ProductOptionInventoryUpdater
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.inventory.service.ProductOptionUpdater
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shim that adapts ProductOptionInventoryUpdater interface to ProductOptionUpdater implementation.
 */
@Singleton
internal class CatalogsProductOptionInventoryUpdater @Inject constructor(
    private val productOptionUpdater: ProductOptionUpdater,
) : ProductOptionInventoryUpdater {
    override fun updateProductOptions(
        session: WriteSession,
        updates: Collection<ProductOptionInventoryUpdater.ProductOptionUpdate>,
    ) {
        if (updates.isEmpty()) return

        val tokens = updates.map { it.productOptionToken }
        val dbOptionsByToken = ProductOptionQueries.findByTokens(session, tokens).associateBy { it.token }

        val updaterUpdates = updates.mapNotNull { update ->
            val dbOption = dbOptionsByToken[update.productOptionToken] ?: return@mapNotNull null
            ProductOptionUpdater.ProductOptionUpdate(
                dbProductOption = dbOption,
                state = update.state,
                backorderedUntilDate = update.backorderedUntilDate,
            )
        }

        productOptionUpdater.updateProductOptions(
            session = session,
            updates = updaterUpdates,
        )
    }
}

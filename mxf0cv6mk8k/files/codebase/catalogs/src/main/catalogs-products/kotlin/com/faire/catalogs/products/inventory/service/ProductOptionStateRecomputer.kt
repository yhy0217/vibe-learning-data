package com.faire.catalogs.products.inventory.service

import com.faire.catalogs.inventory.api.InventoryProductOptionStateRecomputer
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides a simple mechanism to recompute the state of product options with some mechanisms to know when to retry due
 * to replication.
 */
@Singleton
internal class ProductOptionStateRecomputer @Inject constructor(
    private val transactor: Transactor,
    private val productOptionUpdater: ProductOptionUpdater,
) : InventoryProductOptionStateRecomputer {
    override fun recomputeStateForOptions(productToken: Token<PRODUCT>, optionTokens: Set<Token<PRODUCT_OPTION>>) {
        if (optionTokens.isEmpty()) return

        return transactor.callPrimary { session ->
            val dbProductOptionsToRecompute = getOptionsToRecompute(
                session = session,
                productToken = productToken,
                optionTokens = optionTokens,
            )
            if (dbProductOptionsToRecompute.isEmpty()) return@callPrimary

            // Do a "no-op" update which will recalculate the states of the product options and only
            // update them if needed.
            productOptionUpdater.updateProductOptions(
                session = session,
                updates = dbProductOptionsToRecompute.map { dbProductOption ->
                    ProductOptionUpdater.ProductOptionUpdate(
                        dbProductOption = dbProductOption,
                        state = null,
                        backorderedUntilDate = dbProductOption.states.backorderedUntilDate,
                    )
                },
            )
        }
    }

    private fun getOptionsToRecompute(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogProductOption> {
        if (optionTokens.isEmpty()) return listOf()

        val dbProductOptions = ProductOptionQueries.findByTokens(session, optionTokens)

        require(dbProductOptions.all { it.productToken == productToken }) {
            "All product options must belong to product: $productToken"
        }

        return dbProductOptions
    }
}

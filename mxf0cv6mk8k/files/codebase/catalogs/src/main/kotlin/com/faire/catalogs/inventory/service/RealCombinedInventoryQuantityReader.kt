package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionInventoryUnitQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RealCombinedInventoryQuantityReader @Inject constructor() : CombinedInventoryQuantityReader {
    override fun getCombinedQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }

        return ProductOptionInventoryUnitQueries.listFromProductOptionTokens(session, productOptionTokens)
            .associate { unit ->
                unit.token to OptionInventoryQuantities(
                    onHand = unit.replicatedOnHandUnits,
                    committed = unit.replicatedCommittedUnits,
                )
            }
    }

    override fun getCombinedAvailableInventoryInfoInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryInformation> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }

        return ProductOptionAvailableInventoryUnitQueries.findByTokens(session, productOptionTokens)
            .associate { unit -> unit.token to InventoryInformation(unit.availableUnits, unit.updatedAt) }
    }
}

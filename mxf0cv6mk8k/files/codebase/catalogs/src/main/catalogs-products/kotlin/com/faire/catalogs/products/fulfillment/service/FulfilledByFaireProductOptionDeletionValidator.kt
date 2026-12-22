package com.faire.catalogs.products.fulfillment.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.service.ProductDeletionException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireProductOptionDeletionValidator @Inject constructor(
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader,
) {
    fun checkProductOptionHasNoFaireInventory(
        session: ReadSession,
        dbProductOption: DbCatalogProductOption,
    ) {
        checkOptionsHaveNoFaireInventory(
            session = session,
            brandToken = dbProductOption.brandToken,
            optionTokens = setOf(dbProductOption.token),
        )
    }

    fun checkProductHasNoOptionsWithFaireInventory(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ) {
        checkOptionsHaveNoFaireInventory(
            session = session,
            brandToken = dbProduct.brandToken,
            optionTokens = dbProduct.getNonDeletedOptions().mapToSet { it.token },
        )
    }

    private fun checkOptionsHaveNoFaireInventory(
        session: ReadSession,
        brandToken: Token<BRAND>,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        if (hasFaireLocationInventory(session, brandToken, optionTokens)) {
            throw ProductDeletionException(
                type = ProductDeletionException.Type.CANNOT_DELETE_FULFILLED_BY_FAIRE_OPTION_WITH_INVENTORY,
            )
        }
    }

    private fun hasFaireLocationInventory(
        session: ReadSession,
        brandToken: Token<BRAND>,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Boolean {
        if (optionTokens.isEmpty()) return false

        val hasFaireLocation = InventoryLocationQueries.findByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.FAIRE,
        ).isNotEmpty()
        if (!hasFaireLocation) return false

        return inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(
            session = session,
            brandToken = brandToken,
            productOptionTokens = optionTokens,
        )
            .filter { it.managedBy == InventoryLocationManagedBy.FAIRE }
            .any { location ->
                location.quantitiesByOption.values.any {
                    FulfilledByFaireProductOptionDeletionChecker.hasStock(it.onHand)
                }
            }
    }
}

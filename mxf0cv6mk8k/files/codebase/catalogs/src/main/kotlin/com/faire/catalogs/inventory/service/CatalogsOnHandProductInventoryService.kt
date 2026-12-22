package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsOnHandProductInventoryService @Inject constructor(
    private val inventoryServiceRouter: InventoryServiceRouter,
) : OnHandProductInventoryService {
    override fun resetOnHandUnitsInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHandQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        inventoryServiceRouter.resetOnHandUnitsInSession(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = onHandQuantity,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    override fun resetMultiLocationOnHandUnitsInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        faireLocationOnHand: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        brandLocationOnHand: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ) {
        inventoryServiceRouter.lockForWrite(
            session = session,
            productOptionTokens = faireLocationOnHand.keys + brandLocationOnHand.keys,
        )
        resetOnHandAtManagedLocation(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            managedBy = InventoryLocationManagedBy.BRAND,
            onHandByOptionToken = brandLocationOnHand,
            changeSource = changeSource,
        )
        resetOnHandAtManagedLocation(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            managedBy = InventoryLocationManagedBy.FAIRE,
            onHandByOptionToken = faireLocationOnHand,
            changeSource = changeSource,
        )
    }

    override fun resetAvailableUnits(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
    ) {
        inventoryServiceRouter.resetAvailableUnits(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            availableQuantity = availableQuantity,
            changeSource = changeSource,
        )
    }

    private fun resetOnHandAtManagedLocation(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        managedBy: InventoryLocationManagedBy,
        onHandByOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ) {
        if (onHandByOptionToken.isEmpty()) {
            return
        }
        val dbLocation = checkNotNull(
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(session, brandToken, managedBy),
        ) { "Brand $brandToken has no $managedBy inventory location" }
        inventoryServiceRouter.resetOnHandUnits(
            session = session,
            productToken = productToken,
            quantitiesByProductOptionToken = onHandByOptionToken,
            changeSource = changeSource,
            inventoryLocationToken = dbLocation.token,
        )
    }
}

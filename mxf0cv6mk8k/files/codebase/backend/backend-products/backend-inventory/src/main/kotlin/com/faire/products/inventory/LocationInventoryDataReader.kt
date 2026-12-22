// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.product.OwningBrandCache
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.product.inventory.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.product.inventory.ProductOptionLocationOnHandInventoryUnitQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_TOKENS_PER_QUERY = 1000

@Singleton
internal class LocationInventoryDataReader @Inject constructor(
    private val owningBrandCache: OwningBrandCache,
) : BackendInventoryServiceRouter {
    override fun getBrandLocationQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities> {
        return readQuantities(session, productOptionTokens, inventoryLocationToken = null)
    }

    override fun getQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities> {
        return readQuantities(session, productOptionTokens, inventoryLocationToken)
    }

    private fun readQuantities(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }
        val brandByOption = owningBrandCache.getOwningBrandForOptions(productOptionTokens)
        return productOptionTokens
            .groupBy { optionToken ->
                brandByOption[optionToken]
                    ?: throw notFound(entityToken = optionToken, message = "Product option does not exist")
            }
            .entries
            .flatMap { (brandToken, optionTokensForBrand) ->
                val locationToken = resolveInventoryLocationToken(
                    session = session,
                    brandToken = brandToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
                readAtLocationWithUnstockedFaireOptions(
                    session = session,
                    brandToken = brandToken,
                    productOptionTokens = optionTokensForBrand,
                    inventoryLocationToken = locationToken,
                ).entries
            }
            .associate { it.toPair() }
    }

    private fun readAtLocationWithUnstockedFaireOptions(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities> {
        val quantities = readAtLocation(session, productOptionTokens, inventoryLocationToken)
            .associate { unit -> unit.productOptionToken to unit.toQuantities() }
        val unstockedOptionTokens = productOptionTokens - quantities.keys
        if (unstockedOptionTokens.isEmpty()) {
            return quantities
        }
        val dbLocation = InventoryLocationQueries.findByTokenOrNull(session, inventoryLocationToken)
        if (dbLocation?.managedBy != InventoryLocationManagedBy.FAIRE || dbLocation.brandToken != brandToken) {
            return quantities
        }
        val unstocked = BackendOptionInventoryQuantities(
            onHand = InventoryQuantity.Quantity.Zero,
            committed = InventoryQuantity.Quantity.Zero,
        )
        return quantities + unstockedOptionTokens.associateWith { unstocked }
    }

    override fun getOnHandQuantitiesForBrandProductsPaginatedInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        limit: Int,
        after: OptionInventoryKey?,
    ): List<BackendOptionOnHandInventoryQuantityRow> {
        if (productTokens.isEmpty()) {
            return listOf()
        }
        val locationToken = resolveInventoryLocationToken(
            session = session,
            brandToken = brandToken,
            inventoryLocationToken = inventoryLocationToken,
        )
        return ProductOptionLocationOnHandInventoryUnitQueries
            .findByBrandTokenAndProductTokensAndInventoryLocationToken(
                session = session,
                brandToken = brandToken,
                productTokens = productTokens,
                inventoryLocationToken = locationToken,
                limit = limit,
                after = after,
            )
            .map { unit ->
                BackendOptionOnHandInventoryQuantityRow(
                    OptionInventoryKey(unit.productToken, unit.productOptionToken),
                    unit.onHandUnits,
                )
            }
    }

    private fun resolveInventoryLocationToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Token<INVENTORY_LOCATION> {
        if (inventoryLocationToken != null) {
            return inventoryLocationToken
        }
        val brandManagedLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.BRAND,
        )
        return requireNotNull(brandManagedLocation) {
            "Expected a BRAND-managed inventory location for $brandToken"
        }.token
    }

    private fun readAtLocation(
        session: ReadSession,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): List<DbBackendProductOptionLocationAvailableInventoryUnit> {
        return productOptionTokens.chunked(MAX_TOKENS_PER_QUERY).flatMap { tokens ->
            ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = tokens,
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }
}

private fun DbBackendProductOptionLocationAvailableInventoryUnit.toQuantities(): BackendOptionInventoryQuantities =
    BackendOptionInventoryQuantities(
        onHand = replicatedOnHandUnits,
        committed = replicatedCommittedUnits,
    )

package com.faire.catalogs.inventory.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.client.service.InventoryWriteLocationResolver
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationCommittedInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product.OwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_TOKENS_PER_QUERY = 1000

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class LocationInventoryDataManipulator @Inject constructor(
    private val owningBrandCache: OwningBrandCache,
    private val brandReferenceFetcher: BrandReferenceFetcher,
    private val availableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory,
) : InventoryServiceRouter, InventoryQuantitiesByLocationReader {
    override fun lockForWrite(
        session: WriteSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ) {
        val brandTokenByProductOptionToken = owningBrandCache.getOwningBrandForOptions(productOptionTokens)
        val brandTokensWithWriteLocation = brandTokenByProductOptionToken.values
            .toSet()
            .filterTo(mutableSetOf()) { brandToken ->
                InventoryWriteLocationResolver.resolve(
                    session = session,
                    brandToken = brandToken,
                    requestedInventoryLocationToken = null,
                ) != null
            }
        DbCatalogsProductOptionAvailableInventoryUnit.lockAllForUpdate(
            session = session,
            productOptionTokens = brandTokenByProductOptionToken
                .filterValues { brandToken -> brandToken in brandTokensWithWriteLocation }
                .keys,
        )
    }

    override fun resetOnHandUnitsInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHandQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = setOf(productOptionToken),
            onHandResetsByProductOptionToken = mapOf(productOptionToken to onHandQuantity),
        )
        resetOnHand(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            inventoryLocationToken = locationToken,
            quantitiesByProductOptionToken = mapOf(productOptionToken to onHandQuantity),
        )
    }

    override fun resetAvailableUnits(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        resetAvailableUnitsForBrand(
            session = session,
            brandToken = brandToken,
            resets = listOf(
                ProductAvailableUnitsReset(
                    productToken = productToken,
                    availableQuantitiesByProductOptionToken = mapOf(productOptionToken to availableQuantity),
                ),
            ),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    override fun resetAvailableUnitsForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        resets: List<ProductAvailableUnitsReset>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val productByOption = resets.asSequence()
            .flatMap { reset ->
                reset.availableQuantitiesByProductOptionToken.keys.asSequence().map { it to reset.productToken }
            }
            .toMap()
        if (productByOption.isEmpty()) {
            return
        }
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = productByOption.keys,
        )
        val rowsByOption = lockAtLocation(
            session = session,
            brandToken = brandToken,
            productTokensByOptionToken = productByOption,
            inventoryLocationToken = locationToken,
            onHandOptionTokens = productByOption.keys,
            committedOptionTokens = productByOption.keys,
        )
        val availableQuantities = resets.flatMap { it.availableQuantitiesByProductOptionToken.entries }
        for ((productOptionToken, availableQuantity) in availableQuantities) {
            val rows = rowsByOption.getValue(productOptionToken)
            rows.onHandUnits = when (availableQuantity) {
                is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
                is InventoryQuantity.Quantity -> availableQuantity + rows.committedUnits
            }
        }
        rowsByOption.values.forEach { it.update(session) }
    }

    override fun adjustOnHandUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        adjustments: List<ProductOptionInventoryAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (adjustments.isEmpty()) {
            return
        }

        val brandToken = owningBrandCache.getOwningBrand(productToken)
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = adjustments.mapToSet { it.productOptionToken },
        )
        adjustOnHand(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            inventoryLocationToken = locationToken,
            adjustments = adjustments,
        )
    }

    override fun adjustCommittedUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        adjustments: List<ProductOptionInventoryAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (adjustments.isEmpty()) {
            return
        }

        val brandToken = owningBrandCache.getOwningBrand(productToken)
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = adjustments.mapToSet { it.productOptionToken },
        )
        adjustCommitted(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            inventoryLocationToken = locationToken,
            adjustments = adjustments,
        )
    }

    override fun resetOnHandUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        quantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (quantitiesByProductOptionToken.isEmpty()) {
            return
        }

        val brandToken = owningBrandCache.getOwningBrand(productToken)
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = quantitiesByProductOptionToken.keys,
            onHandResetsByProductOptionToken = quantitiesByProductOptionToken,
        )
        resetOnHand(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            inventoryLocationToken = locationToken,
            quantitiesByProductOptionToken = quantitiesByProductOptionToken,
        )
    }

    override fun resetCommittedUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        quantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, Quantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (quantitiesByProductOptionToken.isEmpty()) {
            return
        }

        val brandToken = owningBrandCache.getOwningBrand(productToken)
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = quantitiesByProductOptionToken.keys,
        )
        resetCommitted(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            inventoryLocationToken = locationToken,
            quantitiesByProductOptionToken = quantitiesByProductOptionToken,
        )
    }

    override fun resetUnitsForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        resets: List<ProductInventoryReset>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val onHandByOption = resets.asSequence()
            .flatMap { it.onHandQuantitiesByProductOptionToken.asSequence() }
            .associate { it.toPair() }
        val committedByOption = resets.asSequence()
            .flatMap { it.committedQuantitiesByProductOptionToken.asSequence() }
            .associate { it.toPair() }
        val productByOption = resets.asSequence()
            .flatMap { reset ->
                (reset.onHandQuantitiesByProductOptionToken.keys + reset.committedQuantitiesByProductOptionToken.keys)
                    .asSequence()
                    .map { it to reset.productToken }
            }
            .toMap()
        if (productByOption.isEmpty()) {
            return
        }
        val locationToken = resolveInventoryLocationTokenForWrite(
            session = session,
            brandToken = brandToken,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        FaireLocationRowCreationValidator.requireOnHandCreatedFirst(
            session = session,
            inventoryLocationToken = inventoryLocationToken,
            productOptionTokens = productByOption.keys,
            onHandResetsByProductOptionToken = onHandByOption,
        )
        val rowsByOption = lockAtLocation(
            session = session,
            brandToken = brandToken,
            productTokensByOptionToken = productByOption,
            inventoryLocationToken = locationToken,
            onHandOptionTokens = onHandByOption.keys,
            committedOptionTokens = committedByOption.keys,
        )
        for ((productOptionToken, onHandUnits) in onHandByOption) {
            rowsByOption.getValue(productOptionToken).onHandUnits = onHandUnits
        }
        for ((productOptionToken, committedUnits) in committedByOption) {
            rowsByOption.getValue(productOptionToken).committedUnits = committedUnits
        }
        rowsByOption.values.forEach { it.update(session) }
    }

    override fun getQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities> {
        if (productOptionTokens.isEmpty()) {
            return mapOf()
        }
        val brandByOption = owningBrandCache.getOwningBrandForOptions(productOptionTokens)
        val optionTokenWithoutBrand = productOptionTokens.firstOrNull { it !in brandByOption }
        if (optionTokenWithoutBrand != null) {
            throw notFound(entityToken = optionTokenWithoutBrand, message = "Product option does not exist")
        }
        // The public interface allows mixed-brand option tokens, but callers in practice pass one brand.
        // We partition defensively; most calls result in a single query.
        return brandByOption.entries
            .groupBy({ it.value }, { it.key })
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
                    productOptionTokens = optionTokensForBrand.toSet(),
                    inventoryLocationToken = locationToken,
                ).entries
            }
            .associate { it.toPair() }
    }

    override fun getQuantitiesByLocationInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<LocationInventoryQuantities> {
        val ownedOptionTokens = owningBrandCache.getOwningBrandForOptions(productOptionTokens)
            .filterValues { it == brandToken }
            .keys
        if (ownedOptionTokens.isEmpty()) {
            return listOf()
        }

        val dbLocations = InventoryLocationQueries.findByBrandToken(session, brandToken)
        require(dbLocations.isNotEmpty()) {
            "Expected an inventory location for $brandToken"
        }
        return dbLocations.map { dbLocation ->
            LocationInventoryQuantities(
                inventoryLocationToken = dbLocation.token,
                managedBy = dbLocation.managedBy,
                quantitiesByOption = getQuantitiesInSession(
                    session = session,
                    productOptionTokens = ownedOptionTokens,
                    inventoryLocationToken = dbLocation.token,
                ),
            )
        }
    }

    private fun readAtLocationWithUnstockedFaireOptions(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities> {
        val quantities = readAtLocation(session, productOptionTokens, inventoryLocationToken)
        val unstockedOptionTokens = productOptionTokens - quantities.keys
        if (unstockedOptionTokens.isEmpty()) {
            return quantities
        }
        val dbLocation = InventoryLocationQueries.findByTokenOrNull(session, inventoryLocationToken)
        if (dbLocation?.managedBy != InventoryLocationManagedBy.FAIRE || dbLocation.brandToken != brandToken) {
            return quantities
        }
        val unstocked = OptionInventoryQuantities(onHand = Quantity.Zero, committed = Quantity.Zero)
        return quantities + unstockedOptionTokens.associateWith { unstocked }
    }

    private fun resetOnHand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        quantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
    ) {
        val rowsByOption = lockAtLocation(
            session = session,
            brandToken = brandToken,
            productTokensByOptionToken = quantitiesByProductOptionToken.mapValues { productToken },
            inventoryLocationToken = inventoryLocationToken,
            onHandOptionTokens = quantitiesByProductOptionToken.keys,
        )
        for ((productOptionToken, onHandUnits) in quantitiesByProductOptionToken) {
            rowsByOption.getValue(productOptionToken).onHandUnits = onHandUnits
        }
        rowsByOption.values.forEach { it.update(session) }
    }

    private fun adjustOnHand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        adjustments: List<ProductOptionInventoryAdjustment>,
    ) {
        val rowsByOption = lockAtLocation(
            session = session,
            brandToken = brandToken,
            productTokensByOptionToken = adjustments.associate { it.productOptionToken to productToken },
            inventoryLocationToken = inventoryLocationToken,
            onHandOptionTokens = adjustments.mapToSet { it.productOptionToken },
        )
        val isOffboardedFaireLocation = isOffboardedFaireLocation(session, brandToken, inventoryLocationToken)
        for (adjustment in adjustments) {
            val row = rowsByOption.getValue(adjustment.productOptionToken)
            val onHand = row.onHandUnits
            // Checks `is Quantity` rather than `!is Untracked` so onHand smart-casts for the bounds below.
            row.onHandUnits = if (isOffboardedFaireLocation && onHand is Quantity) {
                val adjusted = (onHand + adjustment.adjustment).quantity
                Quantity.get(adjusted.coerceIn(minOf(onHand.quantity, 0L), maxOf(onHand.quantity, 0L)))
            } else {
                onHand + adjustment.adjustment
            }
        }
        rowsByOption.values.forEach { it.update(session) }
    }

    private fun isOffboardedFaireLocation(
        session: ReadSession,
        brandToken: Token<BRAND>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Boolean {
        val managedBy = InventoryLocationQueries.findByTokenOrNull(session, inventoryLocationToken)?.managedBy
        return managedBy == InventoryLocationManagedBy.FAIRE && !brandReferenceFetcher.isFbfBrand(session, brandToken)
    }

    private fun adjustCommitted(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        adjustments: List<ProductOptionInventoryAdjustment>,
    ) {
        val rowsByOption = lockAtLocation(
            session = session,
            brandToken = brandToken,
            productTokensByOptionToken = adjustments.associate { it.productOptionToken to productToken },
            inventoryLocationToken = inventoryLocationToken,
            committedOptionTokens = adjustments.mapToSet { it.productOptionToken },
        )
        for (adjustment in adjustments) {
            rowsByOption.getValue(adjustment.productOptionToken).committedUnits += adjustment.adjustment
        }
        rowsByOption.values.forEach { it.update(session) }
    }

    private fun resetCommitted(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        quantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, Quantity>,
    ) {
        val rowsByOption = lockAtLocation(
            session = session,
            brandToken = brandToken,
            productTokensByOptionToken = quantitiesByProductOptionToken.mapValues { productToken },
            inventoryLocationToken = inventoryLocationToken,
            committedOptionTokens = quantitiesByProductOptionToken.keys,
        )
        for ((productOptionToken, committedUnits) in quantitiesByProductOptionToken) {
            rowsByOption.getValue(productOptionToken).committedUnits = committedUnits
        }
        rowsByOption.values.forEach { it.update(session) }
    }

    /**
     * Locks rows in a fixed order: the option-level rollup rows first, then the location available, on hand and
     * committed rows. Every inventory writer must take the rollup row first so that only one writer touches an
     * option's location rows at a time; reordering these locks reintroduces the deadlock between writers.
     */
    private fun lockAtLocation(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productTokensByOptionToken: Map<Token<PRODUCT_OPTION>, Token<PRODUCT>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHandOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
        committedOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
    ): Map<Token<PRODUCT_OPTION>, LockedLocationInventory> {
        val productOptionTokens = productTokensByOptionToken.keys
        DbCatalogsProductOptionAvailableInventoryUnit.lockAllForUpdate(session, productOptionTokens)
        val availableByOption = ProductOptionLocationAvailableInventoryUnitQueries
            .findByProductOptionTokensAndInventoryLocationTokenForUpdate(
                session = session,
                productOptionTokens = productOptionTokens,
                inventoryLocationToken = inventoryLocationToken,
            )
            .associateBy { it.productOptionToken }
        val onHandByOption = ProductOptionLocationOnHandInventoryUnitQueries
            .findByProductOptionTokensAndInventoryLocationTokenForUpdate(
                session = session,
                productOptionTokens = onHandOptionTokens,
                inventoryLocationToken = inventoryLocationToken,
            )
            .associateBy { it.productOptionToken }
        val committedByOption = ProductOptionLocationCommittedInventoryUnitQueries
            .findByProductOptionTokensAndInventoryLocationTokenForUpdate(
                session = session,
                productOptionTokens = committedOptionTokens,
                inventoryLocationToken = inventoryLocationToken,
            )
            .associateBy { it.productOptionToken }

        return productTokensByOptionToken.mapValues { (productOptionToken, productToken) ->
            val dbAvailable = availableByOption[productOptionToken]
            val dbOnHand = onHandByOption[productOptionToken]
            val dbCommitted = committedByOption[productOptionToken]
            when {
                dbAvailable == null -> LockedLocationInventory(
                    availableFactory.create(
                        session = session,
                        brandToken = brandToken,
                        productToken = productToken,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = inventoryLocationToken,
                    ),
                )
                (productOptionToken in onHandOptionTokens && dbOnHand == null) ||
                    (productOptionToken in committedOptionTokens && dbCommitted == null) -> {
                    availableFactory.attachMissingRows(
                        session = session,
                        brandToken = brandToken,
                        productToken = productToken,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = inventoryLocationToken,
                        availableInventory = dbAvailable,
                    )
                    LockedLocationInventory(dbAvailable)
                }
                else -> LockedLocationInventory(dbAvailable, dbOnHand, dbCommitted)
            }
        }
    }

    private fun resolveInventoryLocationTokenForWrite(
        session: ReadSession,
        brandToken: Token<BRAND>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Token<INVENTORY_LOCATION> {
        if (inventoryLocationToken == null) {
            return resolveInventoryLocationToken(
                session = session,
                brandToken = brandToken,
                inventoryLocationToken = null,
            )
        }
        FaireLocationWriteGuard.requireAllowed(
            inventoryLocationToken = inventoryLocationToken,
            managedBy = InventoryLocationQueries.findByTokenOrNull(session, inventoryLocationToken)?.managedBy,
            changeSource = changeSource,
        )
        return inventoryLocationToken
    }

    private fun resolveInventoryLocationToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Token<INVENTORY_LOCATION> {
        return requireNotNull(
            InventoryWriteLocationResolver.resolve(
                session = session,
                brandToken = brandToken,
                requestedInventoryLocationToken = inventoryLocationToken,
            ),
        ) {
            "Expected a BRAND-managed inventory location for $brandToken"
        }
    }

    private fun readAtLocation(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities> {
        return productOptionTokens.chunked(MAX_TOKENS_PER_QUERY).flatMap { tokens ->
            ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = tokens,
                inventoryLocationToken = inventoryLocationToken,
            )
        }.associate { unit ->
            unit.productOptionToken to OptionInventoryQuantities(
                onHand = unit.replicatedOnHandUnits,
                committed = unit.replicatedCommittedUnits,
            )
        }
    }
}

private class LockedLocationInventory(
    private val dbAvailable: DbCatalogsProductOptionLocationAvailableInventoryUnit,
    private val dbOnHand: DbCatalogsProductOptionLocationOnHandInventoryUnit?,
    private val dbCommitted: DbCatalogsProductOptionLocationCommittedInventoryUnit?,
) {
    constructor(dbAvailable: DbCatalogsProductOptionLocationAvailableInventoryUnit) :
        this(dbAvailable, dbAvailable.onHandInventory, dbAvailable.committedInventory)

    var onHandUnits: InventoryQuantity
        get() = checkNotNull(dbOnHand).onHandUnits
        set(value) {
            checkNotNull(dbOnHand).onHandUnits = value
        }

    var committedUnits: Quantity
        get() = checkNotNull(dbCommitted).committedUnits
        set(value) {
            checkNotNull(dbCommitted).committedUnits = value
        }

    fun update(session: WriteSession) {
        if (dbOnHand != null) {
            session.update(dbOnHand)
            dbAvailable.replicatedOnHandUnits = dbOnHand.onHandUnits
        }
        if (dbCommitted != null) {
            session.update(dbCommitted)
            dbAvailable.replicatedCommittedUnits = dbCommitted.committedUnits
        }
        session.update(dbAvailable)
    }
}

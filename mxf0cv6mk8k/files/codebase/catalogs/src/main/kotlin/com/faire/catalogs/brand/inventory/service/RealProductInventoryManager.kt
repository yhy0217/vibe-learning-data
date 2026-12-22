package com.faire.catalogs.brand.inventory.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.inventory.api.InventoryAndStateUpdate
import com.faire.catalogs.inventory.api.InventoryProductOptionRef
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryProductReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.InventorySignalSyncOrchestrator
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.api.ProductOptionInventoryUpdater
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.catalogs.inventory.service.ProductAvailableUnitsReset
import com.faire.catalogs.inventory.service.ProductInventoryReset
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val PRODUCT_TRANSACTION_CHUNK_SIZE = 10
private const val OPTION_TRANSACTION_CHUNK_SIZE = 20

/**
 * This is a convenience wrapper around inventory quantity and product state/availability management. i.e. It updates
 * the inventory level, then manually updates the product/option states accordingly.
 */
@Singleton
@OpenForTesting
internal class RealProductInventoryManager @Inject constructor(
    private val transactor: Transactor,
    private val productOptionInventoryUpdater: ProductOptionInventoryUpdater,
    private val productReferenceFetcher: InventoryProductReferenceFetcher,
    private val productOptionReferenceFetcher: InventoryProductOptionReferenceFetcher,
    private val productChangeSourceContext: ProductChangeSourceContext,
    private val orchestrator: InventorySignalSyncOrchestrator,
    private val productSearchIndexRefresher: BrandProductSearchIndexRefresher,
    private val inventoryQuantityReader: InventoryQuantityReader,
    private val inventoryServiceRouter: InventoryServiceRouter,
) : ProductInventoryManager {
    override fun updateOnHandInventory(
        productToken: Token<PRODUCT>,
        quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        val optionRefs = transactor.callPrimary { session ->
            val optionRefsToUpdate = getOptionsToUpdate(session, productToken, quantities.keys)

            updateProductOptionOnHandUnits(
                session = session,
                changeSource = changeSource,
                updates = optionRefsToUpdate.map { ref ->
                    ref.toInventoryChange(
                        inventoryQuantity = quantities.getValue(ref.token),
                        state = null,
                        backorderedUntilDate = ref.states.backorderedUntilDate,
                    )
                },
            )

            optionRefsToUpdate
        }
        if (optionRefs.isEmpty()) {
            return@withChangeSource
        }

        val brandToken = optionRefs.first().brandToken
        val touchedOptionTokens = optionRefs.mapToSet { it.token }
        if (orchestrator.maybeRecomputeAfterCommit(productToken, touchedOptionTokens, changeSource)) {
            maybeRefreshIndexInline(brandToken, productToken, changeSource)
        }
    }

    override fun updateOnHandInventories(
        onHandUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        // productToken -> (brandToken, touched option tokens) accumulated across chunk transactions.
        val touchedByProduct = mutableMapOf<Token<PRODUCT>, Pair<Token<BRAND>, MutableSet<Token<PRODUCT_OPTION>>>>()

        // A better algorithm would be to group these updates by product token before they get here
        transactor.runBulkOnChunkedList(
            inputList = onHandUnitsByOptionTokens.keys,
            chunkSize = OPTION_TRANSACTION_CHUNK_SIZE,
        ) { session, optionTokens ->
            val optionRefs = productOptionReferenceFetcher.findByTokens(session, optionTokens)
            val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(
                session = session,
                productOptionTokens = optionRefs.mapToSet { it.token },
            )
            val optionsToUpdate = optionRefs
                .filter { ref ->
                    val valueChanged = quantitiesByOption[ref.token]?.onHand !=
                        onHandUnitsByOptionTokens.getValue(ref.token)
                    valueChanged && ref.states.lifecycleState != Product.LifecycleState.SOFT_DELETED
                }

            updateProductOptionOnHandUnits(
                session = session,
                changeSource = changeSource,
                updates = optionsToUpdate.map { ref ->
                    ref.toInventoryChange(
                        inventoryQuantity = onHandUnitsByOptionTokens.getValue(ref.token),
                        state = null,
                        backorderedUntilDate = null,
                    )
                },
            )

            val touchedByProductInChunk = optionsToUpdate.groupBy { it.productToken }
            for ((productToken, opts) in touchedByProductInChunk) {
                val brandToken = opts.first().brandToken
                val entry = touchedByProduct.getOrPut(productToken) { brandToken to mutableSetOf() }
                entry.second += opts.mapToSet { it.token }
            }
        }

        for ((productToken, brandAndTokens) in touchedByProduct) {
            val (brandToken, touchedOptionTokens) = brandAndTokens
            if (orchestrator.maybeRecomputeAfterCommit(productToken, touchedOptionTokens, changeSource)) {
                maybeRefreshIndexInline(brandToken, productToken, changeSource)
            }
        }
    }

    override fun resetInStockInventoryToUntracked(brandToken: Token<BRAND>) {
        val productTokens = transactor.callPrimaryReadOnly { session ->
            productReferenceFetcher.findUndeletedProductTokensForBrand(session, brandToken)
        }
        transactor.runOnChunkedList(productTokens, PRODUCT_TRANSACTION_CHUNK_SIZE) { session, productToken ->
            val optionsToUpdate = productReferenceFetcher.findOptionRefsForProducts(
                session = session,
                productTokens = listOf(productToken),
                includeDeleted = false,
            )

            updateProductOptionOnHandUnits(
                session = session,
                changeSource = null,
                updates = optionsToUpdate.map { ref ->
                    ref.toInventoryChange(
                        inventoryQuantity = InventoryQuantity.Untracked,
                        state = null,
                        backorderedUntilDate = ref.states.backorderedUntilDate,
                    )
                },
            )
        }
    }

    override fun updateAvailableInventory(
        productToken: Token<PRODUCT>,
        quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        val optionRefs = transactor.callPrimary { session ->
            val optionRefsToUpdate = getOptionsToUpdate(session, productToken, quantities.keys)

            updateProductOptionAvailableUnits(
                session = session,
                changeSource = changeSource,
                updates = optionRefsToUpdate.map { ref ->
                    ref.toInventoryChange(
                        inventoryQuantity = quantities.getValue(ref.token),
                        state = null,
                        backorderedUntilDate = ref.states.backorderedUntilDate,
                    )
                },
            )

            optionRefsToUpdate
        }
        if (optionRefs.isEmpty()) {
            return@withChangeSource
        }

        val brandToken = optionRefs.first().brandToken
        val touchedOptionTokens = optionRefs.mapToSet { it.token }
        if (orchestrator.maybeRecomputeAfterCommit(productToken, touchedOptionTokens, changeSource)) {
            maybeRefreshIndexInline(brandToken, productToken, changeSource)
        }
    }

    override fun updateAvailableInventories(
        availableUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        // productToken -> (brandToken, touched option tokens) accumulated across chunk transactions.
        val touchedByProduct = mutableMapOf<Token<PRODUCT>, Pair<Token<BRAND>, MutableSet<Token<PRODUCT_OPTION>>>>()

        transactor.runBulkOnChunkedList(
            inputList = availableUnitsByOptionTokens.keys,
            chunkSize = OPTION_TRANSACTION_CHUNK_SIZE,
        ) { session, optionTokens ->
            val optionRefs = productOptionReferenceFetcher.findByTokens(session, optionTokens)
            val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(
                session = session,
                productOptionTokens = optionRefs.mapToSet { it.token },
            )
            val optionsToUpdate = optionRefs
                .filter { ref ->
                    val valueChanged = quantitiesByOption[ref.token]?.available !=
                        availableUnitsByOptionTokens.getValue(ref.token)
                    valueChanged && ref.states.lifecycleState != Product.LifecycleState.SOFT_DELETED
                }

            updateProductOptionAvailableUnits(
                session = session,
                changeSource = changeSource,
                updates = optionsToUpdate.map { ref ->
                    ref.toInventoryChange(
                        inventoryQuantity = availableUnitsByOptionTokens.getValue(ref.token),
                        state = null,
                        backorderedUntilDate = null,
                    )
                },
            )

            val touchedByProductInChunk = optionsToUpdate.groupBy { it.productToken }
            for ((productToken, updates) in touchedByProductInChunk) {
                val brandToken = updates.first().brandToken
                val entry = touchedByProduct.getOrPut(productToken) { brandToken to mutableSetOf() }
                entry.second += updates.mapToSet { it.token }
            }
        }

        for ((productToken, brandAndTokens) in touchedByProduct) {
            val (brandToken, touchedOptionTokens) = brandAndTokens
            if (orchestrator.maybeRecomputeAfterCommit(productToken, touchedOptionTokens, changeSource)) {
                maybeRefreshIndexInline(brandToken, productToken, changeSource)
            }
        }
    }

    override fun updateAvailableInventoryAndStates(
        session: WriteSession,
        inventoryUpdates: List<InventoryAndStateUpdate>,
        changeSource: ProductCreationSource?,
    ) {
        val productOptions = productOptionReferenceFetcher
            .findByTokensAndAssociate(session, inventoryUpdates.map { it.productOptionToken })

        updateProductOptionAvailableUnits(
            session = session,
            changeSource = changeSource,
            updates = inventoryUpdates.map { update ->
                val optionRef = productOptions.getValue(update.productOptionToken)
                optionRef.toInventoryChange(
                    inventoryQuantity = update.inventoryQuantity,
                    state = update.state,
                    backorderedUntilDate = update.backorderedUntilDate,
                )
            },
        )
    }

    private fun getOptionsToUpdate(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<InventoryProductOptionRef> {
        val optionRefs = productReferenceFetcher.findOptionRefsForProducts(
            session = session,
            productTokens = listOf(productToken),
            includeDeleted = true,
        )
        val optionRefsToUpdate = optionRefs.filter { it.token in productOptionTokens }

        if (optionRefsToUpdate.size < productOptionTokens.size) {
            val missingOptions = (productOptionTokens - optionRefsToUpdate.mapToSet { it.token }).sorted()
            throw badRequest("$productToken has no options with ids: ${missingOptions.joinToString()}")
        }

        return optionRefsToUpdate.filter { !it.states.isDeleted }
    }

    private fun updateProductOptionOnHandUnits(
        session: WriteSession,
        changeSource: ProductCreationSource?,
        updates: Collection<ProductOptionInventoryChange>,
    ) {
        updateProductOptionUnitsPerBrand(session, updates) { brandToken, quantitiesByOptionByProduct ->
            inventoryServiceRouter.resetUnitsForBrand(
                session = session,
                brandToken = brandToken,
                resets = quantitiesByOptionByProduct.map { (productToken, quantitiesByOption) ->
                    ProductInventoryReset(
                        productToken = productToken,
                        onHandQuantitiesByProductOptionToken = quantitiesByOption,
                        committedQuantitiesByProductOptionToken = mapOf(),
                    )
                },
                changeSource = changeSource,
            )
        }
    }

    private fun updateProductOptionAvailableUnits(
        session: WriteSession,
        changeSource: ProductCreationSource?,
        updates: Collection<ProductOptionInventoryChange>,
    ) {
        updateProductOptionUnitsPerBrand(session, updates) { brandToken, quantitiesByOptionByProduct ->
            inventoryServiceRouter.resetAvailableUnitsForBrand(
                session = session,
                brandToken = brandToken,
                resets = quantitiesByOptionByProduct.map { (productToken, quantitiesByOption) ->
                    ProductAvailableUnitsReset(
                        productToken = productToken,
                        availableQuantitiesByProductOptionToken = quantitiesByOption,
                    )
                },
                changeSource = changeSource,
            )
        }
    }

    /**
     * Writes inventory counts as one [resetBrandUnits] call per brand, so the router resolves the brand's inventory
     * location once per brand instead of once per option. Every product's rows are locked up front in one batch by
     * [lockProductsForWrite].
     */
    private fun updateProductOptionUnitsPerBrand(
        session: WriteSession,
        updates: Collection<ProductOptionInventoryChange>,
        resetBrandUnits: (
            brandToken: Token<BRAND>,
            quantitiesByOptionByProduct: Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, InventoryQuantity>>,
        ) -> Unit,
    ) {
        lockProductsForWrite(session, updates)
        for ((brandToken, brandUpdates) in updates.groupBy { it.brandToken }) {
            resetBrandUnits(
                brandToken,
                brandUpdates.groupBy { it.productToken }.mapValues { (_, productUpdates) ->
                    productUpdates.associate { it.productOptionToken to it.inventoryQuantity }
                },
            )
        }

        productOptionInventoryUpdater.updateProductOptions(
            session = session,
            updates = updates.map { change ->
                ProductOptionInventoryUpdater.ProductOptionUpdate(
                    productOptionToken = change.productOptionToken,
                    state = change.state,
                    backorderedUntilDate = change.backorderedUntilDate,
                )
            },
        )
    }

    private fun maybeRefreshIndexInline(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        changeSource: ProductCreationSource?,
    ) {
        val source = changeSource ?: return
        productSearchIndexRefresher.maybeRefreshIndexSynchronously(
            brandToken = brandToken,
            productToken = productToken,
            source = source,
            IndexUpdateRequest.UpdateScope.INVENTORY_SIGNALS,
        )
    }

    private fun lockProductsForWrite(session: WriteSession, updates: Collection<ProductOptionInventoryChange>) {
        val productOptionTokensOfProducts = productReferenceFetcher.findOptionRefsForProducts(
            session = session,
            productTokens = updates.mapToSet { it.productToken },
            includeDeleted = false,
        ).map { it.token }
        inventoryServiceRouter.lockForWrite(
            session = session,
            productOptionTokens = updates.mapToSet { it.productOptionToken } + productOptionTokensOfProducts,
        )
    }

    private data class ProductOptionInventoryChange(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val inventoryQuantity: InventoryQuantity,
        val state: Product.LifecycleState?,
        val backorderedUntilDate: DateTime?,
    )

    private fun InventoryProductOptionRef.toInventoryChange(
        inventoryQuantity: InventoryQuantity,
        state: Product.LifecycleState?,
        backorderedUntilDate: DateTime?,
    ): ProductOptionInventoryChange = ProductOptionInventoryChange(
        productOptionToken = token,
        brandToken = brandToken,
        productToken = productToken,
        inventoryQuantity = inventoryQuantity,
        state = state,
        backorderedUntilDate = backorderedUntilDate,
    )
}

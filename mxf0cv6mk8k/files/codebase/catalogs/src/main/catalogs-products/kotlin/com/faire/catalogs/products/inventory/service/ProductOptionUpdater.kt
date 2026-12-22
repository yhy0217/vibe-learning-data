@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.inventory.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.catalogs.prepack.service.CatalogPrepackMembershipResolver
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.catalogs.products.sale_state.service.ProductSaleStateManager
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Used to update product/product option states after changing inventory levels.
 */
@Singleton
internal class ProductOptionUpdater @Inject constructor(
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val productSaleStateManager: ProductSaleStateManager,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) {
    /**
     * Applies [updates] and recalculates sale state and availability for the touched options and their products.
     */
    fun updateProductOptions(
        session: WriteSession,
        updates: Collection<ProductOptionUpdate>,
    ): List<DbCatalogProductOption> {
        // Collect all of the individual product option update statuses to make sure we only update options once.
        val productOptionUpdateStatusByProductToken = mutableMapOf<Token<PRODUCT>, ProductOptionUpdateStatuses>()
        val combinedAvailableQuantities = readCombinedAvailableQuantities(session, updates)
        val dbProducts = updates.map { update -> update.dbProductOption.product.accessReplicatedAsNotNull() }
            .distinctBy { it.token }
        val productTokensWithPrepackItems = findProductTokensWithPrepackItems(session, dbProducts)

        for (update in updates) {
            val dbProductOption = update.dbProductOption

            // Integrations can send updates for deleted options so we explicitly ignore them to avoid issues later on
            if (dbProductOption.states.isDeleted) continue

            val shouldNotifyOptionBackInStock = !dbProductOption.states.isForSale

            // TODO this can't be removed until we solve computing `DbProductOption` state w/o a `DbProduct`.
            //      The computation should re-computed when the minQty fields update or the option inventory does.
            //      This should be _entirely_ async rather than sync because it would be more resilient to changes.
            val product = dbProductOption.product.accessReplicatedAsNotNull()

            var productOptionUpdateStatus: ProductOptionUpdateStatus = ProductOptionUpdateStatus.NoUpdates

            if (update.state != null && update.state != dbProductOption.states.lifecycleState) {
                productOptionUpdateStatus += productLifecycleStateService.updateOptionLifecycleState(
                    session = session,
                    dbOption = dbProductOption,
                    lifecycleState = update.state,
                )
            }
            if (dbProductOption.states.isPublished) {
                productOptionUpdateStatus += productSaleStateManager.maybeSetPublishedOptionForSale(
                    session = session,
                    dbOption = dbProductOption,
                    backorderedUntilDate = update.backorderedUntilDate?.millis,
                    shouldNotifyBackInStock = shouldNotifyOptionBackInStock,
                    availableQuantity = combinedAvailableQuantities.getValue(dbProductOption.token),
                )
            }

            productOptionUpdateStatus += productBrandAvailabilityManager.recomputeProductOptionAvailability(
                session = session,
                dbProduct = product,
                dbProductOption = dbProductOption,
                backorderedUntilDate = update.backorderedUntilDate,
                availableQuantity = combinedAvailableQuantities.getValue(dbProductOption.token),
            )

            if (productOptionUpdateStatus.hasUpdates) {
                productOptionUpdateStatusByProductToken
                    .compute(dbProductOption.productToken) { _, fromProductOptionUpdate ->
                        (fromProductOptionUpdate ?: ProductOptionUpdateStatuses.EMPTY) + dbProductOption.token
                    }
            }
        }

        // Using the previously computed option updates, we compute the product updates based on the options.
        for (dbProduct in dbProducts) {
            val knownPrepackItems: List<PrepackItemOfProduct>? =
                if (dbProduct.token in productTokensWithPrepackItems) null else listOf()
            val productUpdateStatus = EntityUpdateStatus.merge(
                productSaleAndOrderabilityRecomputer.recompute(
                    session = session,
                    dbProduct = dbProduct,
                    shouldNotifyBackInStock = !dbProduct.states.isForSale,
                    prepackItems = knownPrepackItems,
                ),
                productBrandAvailabilityManager.recomputeProductAvailability(
                    session = session,
                    dbProduct = dbProduct,
                    availableQuantities = combinedAvailableQuantities,
                    prepackItems = knownPrepackItems,
                ),
            )

            if (productUpdateStatus.hasUpdates) {
                session.update(dbProduct)
            }

            productOptionUpdateStatusByProductToken.compute(dbProduct.token) { _, fromProductOptionUpdate ->
                ProductOptionUpdateStatuses.merge(
                    fromProductOptionUpdate ?: ProductOptionUpdateStatuses.EMPTY,
                    productUpdateStatus.productOptionUpdates,
                )
            }
        }

        updateProductsAndOptionsIfNecessary(session, updates, productOptionUpdateStatusByProductToken)

        return updates.asSequence().map { it.dbProductOption }.distinctBy { it.token }.toList()
    }

    /**
     * Available inventory for every non-deleted option of the products in [updates], read in one query. Nothing in
     * [updateProductOptions] writes inventory, so the values stay current for the whole call.
     */
    private fun readCombinedAvailableQuantities(
        session: WriteSession,
        updates: Collection<ProductOptionUpdate>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val nonDeletedOptions = updates.asSequence()
            .map { it.dbProductOption }
            .filterNot { it.states.isDeleted }
        val optionTokens = nonDeletedOptions
            .map { it.product.accessReplicatedAsNotNull() }
            .distinctBy { it.token }
            .flatMap { dbProduct -> dbProduct.getNonDeletedOptions() }
            .plus(nonDeletedOptions)
            .mapToSet { it.token }
        return combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
            session = session,
            productOptionTokens = optionTokens,
        )
    }

    /**
     * Products in [dbProducts] with prepack items in [CatalogPrepackMembershipResolver.MEMBERSHIP_STATES], found with
     * one query per brand. Nothing in [updateProductOptions] adds prepack items, so every other product still has none
     * when it's recomputed. The items of these products aren't passed on: updating options and recomputing sale state
     * can deactivate their prepacks.
     */
    private fun findProductTokensWithPrepackItems(
        session: ReadSession,
        dbProducts: List<DbCatalogProduct>,
    ): Set<Token<PRODUCT>> {
        return dbProducts.groupBy(keySelector = { it.brandToken }, valueTransform = { it.token })
            .flatMapTo(mutableSetOf()) { (brandToken, productTokens) ->
                productTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { productTokensChunk ->
                    ProductCollectionQueries.prepackItemsOfProductsByStates(
                        session = session,
                        brandToken = brandToken,
                        productTokens = productTokensChunk,
                        states = CatalogPrepackMembershipResolver.MEMBERSHIP_STATES,
                    ).keys
                }
            }
    }

    private fun updateProductsAndOptionsIfNecessary(
        session: WriteSession,
        updates: Collection<ProductOptionUpdate>,
        finalProductUpdateStatusByToken: Map<Token<PRODUCT>, ProductOptionUpdateStatuses>,
    ) {
        val productsByToken = updates.fold(mutableMapOf<Token<PRODUCT>, DbCatalogProduct>()) { acc, update ->
            val dbProductOption = update.dbProductOption
            acc.computeIfAbsent(dbProductOption.productToken) { dbProductOption.product.accessReplicatedAsNotNull() }
            acc
        }

        for ((productToken, statuses) in finalProductUpdateStatusByToken) {
            val dbProduct = productsByToken.getValue(productToken)

            val dbOptions = dbProduct.getNonDeletedOptions()
            val optionsByToken = dbOptions.associateBy { it.token }
            for (optionToken in statuses.updatedTokenSet) {
                val dbProductOption = optionsByToken.getValue(optionToken)
                session.update(dbProductOption)
            }
        }
    }

    data class ProductOptionUpdate(
        val dbProductOption: DbCatalogProductOption,
        val state: Product.LifecycleState? = null, // Null -> leave it alone
        val backorderedUntilDate: DateTime? = dbProductOption.states.backorderedUntilDate, // Null -> clear it
    )
}

package com.faire.catalogs.products.sale_state.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.prepack.service.CatalogPrepackMembershipResolver
import com.faire.catalogs.prepack.service.PrePackDeactivator
import com.faire.catalogs.products.api.ProductDelistCriteriaChecker
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses.Companion.associateToStatuses
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.sale_state.metrics.PrepackDraftOnlySalesPausedMetric
import com.faire.catalogs.products.sale_state.service.ProductOpenSizingInventoryUtils.OptionOpenSizingPartitionData
import com.faire.catalogs.products.service.BackInStockNotifier
import com.faire.catalogs.products.service.ProductOrderabilityCountsCalculator
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.prepacks.PrepackPurchasabilityResolver
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

@Singleton
class ProductSaleStateManager @Inject internal constructor(
    private val clock: Clock,
    private val backInStockNotifier: BackInStockNotifier,
    private val prePackDeactivator: PrePackDeactivator,
    private val stringTranslator: StringTranslator,
    private val productOrderabilityCountsCalculator: ProductOrderabilityCountsCalculator,
    private val productDelistCriteriaCheckers: Set<ProductDelistCriteriaChecker>,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) {

    /**
     * Call this after all changes to the product and option properties have been done,
     * and all the option states have been set, since the state of the product is dependent on them.
     *
     * Pass [prepackItems] when the caller already read the product's PUBLISHED and DRAFT prepack items
     * ([CatalogPrepackMembershipResolver.MEMBERSHIP_STATES]) in this transaction and they're still current; otherwise
     * they're read here.
     *
     * return HAS_UPDATES if there is any updates on the DbCatalogProduct, NO_UPDATES otherwise
     */
    internal fun recomputeProductSaleState(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        shouldNotifyBackInStock: Boolean,
        prepackItems: List<PrepackItemOfProduct>? = null,
    ): ProductUpdateStatus {
        if (dbProduct.isCustom) {
            return ProductUpdateStatus.NoUpdates // do nothing for now
        }
        if (dbProduct.states.isDeleted) {
            return ProductUpdateStatus.NoUpdates // do nothing
        }
        if (dbProduct.states.lifecycleState != PUBLISHED) {
            // This synchronizes NOT_FOR_SALE for both UNPUBLISHED AND DRAFT
            val previousStates = dbProduct.states
            dbProduct.states.reAssignLifecycleState()

            return if (previousStates == dbProduct.states) {
                ProductUpdateStatus.NoUpdates
            } else {
                ProductUpdateStatus.OnlyProductUpdates
            }
        }

        if (shouldBeDelisted(session, dbProduct)) {
            makeDelistedProductNotForSale(session, dbProduct)
            return ProductUpdateStatus.NoUpdates
        }

        // Captured before the merge below runs, and compared against the product's rolled-up state at the very end:
        // sibling steps in the merge (and, for mask-less/full product updates, ProductManager's own pre-step) can
        // transiently re-derive FOR_SALE for an option from raw inventory, ignoring the unsellable-only exclusion,
        // before this call re-applies it - so an option's live state mid-call is unreliable for "did this call newly cause
        // a pause", but the product's own rolled-up state isn't touched by any of that until setProductToMaximum-
        // SaleFromOptions below, so comparing it before/after isn't subject to the same false positive.
        val wasAlreadyPausedBeforeRecompute = dbProduct.states.isSalesPaused

        val openSizingStatus = updateOptionSaleStatesForOpenSizing(session, dbProduct)
        val prePackStatus = updateOptionSaleStatesForPrePack(session, dbProduct)
        val (unsellableOnlyPrepackStatus, excludedAnUnsellableOnlyOptionThisCall) =
            updateOptionSaleStatesForUnsellableOnlyPrepackOptions(session, dbProduct, prepackItems)

        val optionUpdateStatus = ProductOptionUpdateStatuses.merge(openSizingStatus, prePackStatus, unsellableOnlyPrepackStatus)

        productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)

        validatePreorderableCannotBeBackordered(session, dbProduct)

        val nonDeletedOptions = dbProduct.getNonDeletedOptions()
        val optionStateCounts = nonDeletedOptions.groupingBy { it.states.state }.eachCount()
        val result = EntityUpdateStatus.merge(
            ProductUpdateStatus.from(productOptionUpdates = optionUpdateStatus),
            setProductToMaximumSaleFromOptions(
                session = session,
                dbProduct = dbProduct,
                optionStateCounts = optionStateCounts,
                shouldNotifyBackInStock = shouldNotifyBackInStock,
                options = nonDeletedOptions,
            ),
        )

        // One increment per product per recompute, not per option, so a product with several options excluded
        // together (the common case - a whole style run sharing one pack) doesn't inflate the count. If the product
        // was already SALES_PAUSED for some other reason (e.g. plain out-of-stock) and this rule excludes additional
        // options without changing the product's overall state, this intentionally doesn't count - the metric is
        // scoped to cases where this rule is the reason the product newly became unavailable.
        val isNewlyPaused = !wasAlreadyPausedBeforeRecompute && dbProduct.states.isSalesPaused
        if (excludedAnUnsellableOnlyOptionThisCall && isNewlyPaused) {
            PrepackDraftOnlySalesPausedMetric.increment()
        }

        return result
    }

    private fun makeDelistedProductNotForSale(session: WriteSession, dbProduct: DbCatalogProduct) {
        dbProduct.states.notForSale()
        val prePacks = ProductCollectionQueries.findPrePacksByProduct(session, dbProduct.token)
        for (prePack in prePacks) {
            prePackDeactivator.deactivatePrePack(session, prePack, shouldUpdateSoldInPrePacksFlag = false)
        }
        session.save(dbProduct)
        return
    }

    private fun shouldBeDelisted(session: ReadSession, dbProduct: DbCatalogProduct): Boolean {
        return productDelistCriteriaCheckers.any { it.shouldBeDelisted(session, dbProduct.token) }
    }

    /**
     * Make the product as sellable as possible from its options.
     */
    private fun setProductToMaximumSaleFromOptions(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        optionStateCounts: Map<Product.State, Int>,
        shouldNotifyBackInStock: Boolean,
        options: List<DbCatalogProductOption>,
    ): ProductUpdateStatus {
        val forSaleCount = optionStateCounts[FOR_SALE] ?: 0
        val salesPausedCount = optionStateCounts[SALES_PAUSED] ?: 0
        val notForSaleCount = optionStateCounts[NOT_FOR_SALE] ?: 0

        val minBackorderedDate = getProductBackorderDateFromOptions(session, dbProduct)

        // these checks are ordered
        return when {
            forSaleCount > 0 -> {
                val productUpdateState = dbProduct.setPublishedAndForSale(clock.currentDateTime())
                if (shouldNotifyBackInStock) {
                    backInStockNotifier.notifyProduct(session, dbProduct.brandToken, dbProduct.token)
                }
                productUpdateState
            }
            salesPausedCount > 0 -> {
                dbProduct.states.setPublishedAndSalesPaused(clock, minBackorderedDate)
            }
            notForSaleCount > 0 -> {
                // FIXME: this is for temporary backwards compatibility
                // we don't log because it will be incredibly noisy
                dbProduct.states.unPublish()
            }
            else -> {
                val optionStates = options.associate { option ->
                    option.token.id to option.states.state
                }
                val errorMessage = "${dbProduct.token} has no non-DELETED options!"
                logger.error(errorMessage, optionStates)

                throw badRequest(errorMessage)
            }
        }
    }

    /**
     * If an option is sold in open sizing (aka per style minimum order quantity),
     * the sale state for all options of the same style may change together.
     * Either we have enough inventory to meet MOQ across all the options (and the remaining inventory can be sold),
     * or we don't (and nothing can be sold)
     */
    private fun updateOptionSaleStatesForOpenSizing(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductOptionUpdateStatuses {
        if (!dbProduct.orderability.isOpenSizing) return ProductOptionUpdateStatuses.EMPTY
        if (dbProduct.brandAvailability.allowSalesWhenOutOfStock) return ProductOptionUpdateStatuses.EMPTY

        // Only consider options which are for sale.
        // Backordered and Discontinued options should not contribute to total inventory counts
        val dbOptionsForSale = dbProduct.getNonDeletedOptions().asSequence()
            .filter { it.states.isForSale }
            .associateBy { it.token }

        val quantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = dbOptionsForSale.keys,
        )

        val dbProductOptionsByInventory = ProductOpenSizingInventoryUtils.partitionProductOptionsByInventory(
            optionData = dbOptionsForSale.values.map { option ->
                val available = quantitiesByOption[option.token]?.available ?: InventoryQuantity.Untracked
                OptionOpenSizingPartitionData.fromDbCatalogProductOption(
                    session = session,
                    dbCatalogProductOption = option,
                    availableQuantity = available,
                )
            },
            perStyleMinOrderQuantity = dbProduct.orderability.perStyleMinOrderQuantity,
        )

        return ProductOptionUpdateStatuses.buildUpdates {
            putAll(
                dbProductOptionsByInventory.optionsInStock.map { token ->
                    val dbOption = dbOptionsForSale.getValue(token)
                    token to dbOption.states.setForSale()
                },
            )

            putAll(
                dbProductOptionsByInventory.optionsOutOfStock.map { token ->
                    val dbOption = dbOptionsForSale.getValue(token)
                    token to dbOption.states.setSalesPaused(clock, backorderedDate = null)
                },
            )
        }
    }

    // check if any options need to be activated/disabled due to prepack
    private fun updateOptionSaleStatesForPrePack(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductOptionUpdateStatuses {
        val prePacks = ProductCollectionQueries.findPrePacksByProduct(session, dbProduct.token)
        if (prePacks.isEmpty() && !dbProduct.isSoldInPrePacks()) return ProductOptionUpdateStatuses.EMPTY

        if (dbProduct.brandAvailability.allowSalesWhenOutOfStock) {
            val productOptions = dbProduct.getNonDeletedOptions().asSequence().filter {
                it.states.isPublished && !it.states.isForSale && it.states.backorderedUntilDate == null
            }

            return productOptions.filter { it.states.isForSale }
                .associateToStatuses { it.token to it.states.setForSale() }
        }

        val prePackOptionTokens = prePacks.flatMap { prePack ->
            prePack.items.mapNotNull { it.productOptionToken }
        }.toSet()
        val quantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = prePackOptionTokens,
        )

        val prePacksWithEnoughInventory = prePacks.filter { prePack ->
            PrepackSellabilityResolver.isSellable(
                items = prePack.items.map { item ->
                    val available = quantitiesByOption[item.productOptionToken]?.available
                    PrepackSellabilityResolver.Item(
                        availableUnits = (available as? InventoryQuantity.Quantity)?.quantity,
                        quantityPerPack = item.quantity,
                    )
                },
                allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock,
            )
        }

        val optionsWithActivePrePack = prePacksWithEnoughInventory.flatMap { prePack ->
            prePack.items.map { checkNotNull(it.productOptionToken) }
        }.toSet()

        return dbProduct.getNonDeletedOptions().associateToStatuses { dbOption ->
            var updateStatus: ProductOptionUpdateStatus = ProductOptionUpdateStatus.NoUpdates
            if (optionsWithActivePrePack.contains(dbOption.token)) {
                // If the prepack is active, it must mean all its options are published
                updateStatus += dbOption.states.setForSale()

                if (!dbOption.orderability.soldInPrePacks) {
                    dbOption.orderability.soldInPrePacks = true
                    updateStatus += ProductOptionUpdateStatus.HasUpdates
                }
            } else {
                if (dbOption.states.isForSale) {
                    // Check it again as individual option and disable it if not enough inventory
                    updateStatus += maybeSetPublishedOptionForSale(
                        session = session,
                        dbOption = dbOption,
                        backorderedUntilDate = null,
                        shouldNotifyBackInStock = false,
                    )
                }

                if (dbOption.orderability.soldInPrePacks) {
                    dbOption.orderability.soldInPrePacks = false
                    updateStatus += ProductOptionUpdateStatus.HasUpdates
                }
            }

            dbOption.token to updateStatus
        }
    }

    /**
     * Pauses (or releases) options that are in a PUBLISHED or DRAFT prepack but in no sellable PUBLISHED one, per
     * [PrepackPurchasabilityResolver.shouldExcludeUnsellableOnlyOptions] on the brand's
     * `enableOpenSizingForUnpublishedPrePacks` setting - mirroring
     * [com.faire.catalogs.products.service.ProductBrandAvailabilityCalculator.isUnsellableOnlyOptionExcludedFromSale], which
     * applies the same rule to `brandAvailability`.
     *
     * Deliberately called as a sibling of [updateOptionSaleStatesForPrePack] rather than folded into it, and run
     * last in [recomputeProductSaleState]'s merge so its overlay wins. [updateOptionSaleStatesForPrePack] exits
     * immediately when the product has no PUBLISHED prepack - so once every prepack on a product is drafted, that
     * function stops running for it entirely, and could never maintain (or later reverse) a pause it started. Even
     * while some other pack on the product is still published (so the gate stays open),
     * [updateOptionSaleStatesForPrePack]'s own per-option branch reassesses an unsellable-only option from raw
     * inventory alone and would put it back FOR_SALE, ignoring the exclusion - which is exactly the reported bug.
     * Running this afterward re-applies the exclusion regardless of which branch fired.
     *
     * Skipped entirely for continue-selling products (`brandAvailability.allowSalesWhenOutOfStock`): the PDP
     * filter and [com.faire.carts.UpdateCartValidator.rejectUnsellableOnlyPrepackOptionsExcludedFromSale] already
     * reject these options unconditionally, independent of sale state, so pausing them would not add any real
     * protection. It would only add churn: [ProductAvailabilityStatusCalculator.isPurchasable][com.faire.core.protos.ProductAvailabilityStatusCalculator.isPurchasable]
     * treats SALES_PAUSED as purchasable whenever `allowSalesWhenOutOfStock` is set, so continue-selling tiles and
     * quick-add would keep offering the option either way - pausing it here buys nothing except a state flip.
     */
    private fun updateOptionSaleStatesForUnsellableOnlyPrepackOptions(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        knownPrepackItems: List<PrepackItemOfProduct>?,
    ): Pair<ProductOptionUpdateStatuses, Boolean> {
        if (dbProduct.brandAvailability.allowSalesWhenOutOfStock) return ProductOptionUpdateStatuses.EMPTY to false

        val unsellableOnlyOptionTokens = computeUnsellableOnlyOptionTokens(session, dbProduct, knownPrepackItems)
        if (unsellableOnlyOptionTokens.isEmpty()) return ProductOptionUpdateStatuses.EMPTY to false

        val enableOpenSizingForUnpublishedPrePacks = ProductPrepackSettingsQueries
            .findByProductToken(session, dbProduct.token)
            ?.enableOpenSizingForUnpublishedPrePacks
        val shouldExclude = PrepackPurchasabilityResolver.shouldExcludeUnsellableOnlyOptions(
            enableOpenSizingForUnpublishedPrePacks,
        )

        val unsellableOnlyOptions = dbProduct.getNonDeletedOptions()
            .filter { it.states.isPublished && it.token.id in unsellableOnlyOptionTokens }

        var excludedAnOption = false
        val updateStatuses = unsellableOnlyOptions.associateToStatuses { dbOption ->
            val updateStatus = if (shouldExclude) {
                // Preserve any brand-set backorder date rather than clearing it: setSalesPaused(backorderedDate =
                // null) unconditionally wipes backorderedUntilDate, which would let a later release (prepack
                // republished, or the setting flipped) restore FOR_SALE from inventory alone, ignoring a
                // still-pending brand-scheduled date.
                val status = dbOption.states.setSalesPaused(clock, backorderedDate = dbOption.states.backorderedUntilDate)
                if (status.hasUpdates) {
                    excludedAnOption = true
                }
                status
            } else if (dbOption.states.isForSale) {
                ProductOptionUpdateStatus.NoUpdates
            } else {
                maybeSetPublishedOptionForSale(
                    session = session,
                    dbOption = dbOption,
                    backorderedUntilDate = dbOption.states.backorderedUntilDate?.millis,
                    shouldNotifyBackInStock = false,
                )
            }
            dbOption.token to updateStatus
        }

        return updateStatuses to excludedAnOption
    }

    private fun computeUnsellableOnlyOptionTokens(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        knownPrepackItems: List<PrepackItemOfProduct>?,
    ): Set<String> {
        val prepackItems = knownPrepackItems ?: ProductCollectionQueries.prepackItemsOfProductByStates(
            session = session,
            brandToken = dbProduct.brandToken,
            productToken = dbProduct.token,
            states = CatalogPrepackMembershipResolver.MEMBERSHIP_STATES,
        )
        val quantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = prepackItems.mapToSet { it.optionToken },
        )

        return CatalogPrepackMembershipResolver.resolveMembership(
            prepackItems = prepackItems,
            availableQuantityByOptionToken = quantitiesByOption.mapValues { (_, quantities) -> quantities.available },
            allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock,
        ).unsellableOnlyOptionTokens
    }

    private fun getProductBackorderDateFromOptions(session: ReadSession, dbProduct: DbCatalogProduct): DateTime? {
        return dbProduct.getNonDeletedOptions().filter { it.states.isSalesPaused }
            .mapNotNull { it.states.backorderedUntilDate }
            .minOrNull()
    }

    /**
     * Current criteria for an option being FOR_SALE:
     * - not backordered (this is currently a manual action my maker or and externalAPI request)
     * - enough stock to sell (above minimum order quantity & case size)
     *
     * Call this after all changes to the product and option properties have been done,
     * since the state of the option is dependent on them.
     *
     * Pass [availableQuantity] when the caller has already read the option's inventory, so a loop over a product's
     * options reads it once rather than once per option. When it is null, the inventory is read here, and only if
     * the sufficiency check needs it.
     *
     * return HAS_UPDATES if there is any updates on the DbCatalogProductOption, NO_UPDATES otherwise
     */
    fun maybeSetPublishedOptionForSale(
        session: WriteSession,
        dbOption: DbCatalogProductOption,
        backorderedUntilDate: Long?,
        shouldNotifyBackInStock: Boolean,
        availableQuantity: InventoryQuantity? = null,
    ): ProductOptionUpdateStatus {
        require(dbOption.states.isPublished)
        var isProductOptionUpdated: ProductOptionUpdateStatus = ProductOptionUpdateStatus.NoUpdates
        if (backorderedUntilDate != null && backorderedUntilDate > clock.currentTimeMillis()) {
            isProductOptionUpdated += dbOption.states.setSalesPaused(clock, DateTimes.fromMillis(backorderedUntilDate))

            prePackDeactivator.deactivatePrePacksWithOption(session, dbOption.token)
        } else if (!hasSufficientInventory(session, dbOption, availableQuantity)) {
            isProductOptionUpdated += dbOption.states.setSalesPaused(clock, backorderedUntilDate?.let { DateTimes.fromMillis(it) })
        } else {
            isProductOptionUpdated += dbOption.states.setForSale()

            if (shouldNotifyBackInStock) {
                backInStockNotifier.notifyProductOption(
                    session,
                    dbOption.brandToken,
                    dbOption.productToken,
                    dbOption.token,
                )
            }
        }

        return isProductOptionUpdated
    }

    /**
     * Re-evaluate the sale state of each published option from its inventory and the product's sufficiency config,
     * mirroring the per-option recompute the `options`-in-mask update loop runs (maybeSetPublishedOptionForSale per
     * published option).
     *
     * Used when a product-level field that affects option sufficiency (e.g. allowSalesWhenOutOfStock,
     * minOrderQuantity) changes without `options` in the update mask, so that loop is skipped. Call this before
     * [recomputeProductSaleState] so the product roll-up - and its open-sizing/prepack steps - see settled options.
     *
     * Pass [availableQuantities] when the caller already read every non-deleted option's inventory in this
     * transaction; otherwise it's read here in one query.
     */
    fun recomputeOptionSaleStates(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        shouldNotifyBackInStock: (DbCatalogProductOption) -> Boolean = { !it.states.isForSale },
        availableQuantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>? = null,
    ): ProductOptionUpdateStatuses {
        val publishedOptions = dbProduct.getNonDeletedOptions().filter { it.states.isPublished }
        val publishedOptionQuantities = availableQuantities
            ?: combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
                session = session,
                productOptionTokens = publishedOptions.mapToSet { it.token },
            )
        return publishedOptions.associateToStatuses { dbOption ->
            dbOption.token to maybeSetPublishedOptionForSale(
                session = session,
                dbOption = dbOption,
                backorderedUntilDate = dbOption.states.backorderedUntilDate?.millis,
                shouldNotifyBackInStock = shouldNotifyBackInStock(dbOption),
                availableQuantity = publishedOptionQuantities.getValue(dbOption.token),
            )
        }
    }

    private fun hasSufficientInventory(
        session: ReadSession,
        dbOption: DbCatalogProductOption,
        availableQuantity: InventoryQuantity?,
    ): Boolean {
        val dbProduct = dbOption.product.accessReplicatedAsNotNull()
        if (dbProduct.brandAvailability.allowSalesWhenOutOfStock) return true

        // Skip checks at the option level here because if a brand sets perStyleMinOrderQuantity they are not
        // explicitly setting minOrderQuantity and unitMultiplier
        // Inventory will be checked in updateOptionSaleStatesForOpenSizing
        if (dbProduct.orderability.isOpenSizing) return true

        val available = availableQuantity ?: combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
            session = session,
            productOptionTokens = setOf(dbOption.token),
        ).getValue(dbOption.token)

        return available.isSufficientToCover(dbProduct.orderability.minimumInStockLevel)
    }

    private fun validatePreorderableCannotBeBackordered(session: ReadSession, dbProduct: DbCatalogProduct) {
        if (!dbProduct.orderability.isPreorderable) return

        val anyOptionsArePreorderableAndHaveBackorderDate = dbProduct.getNonDeletedOptions().asSequence()
            .filter { it.orderability.isPreorder() }
            .any { it.states.backorderedUntilDate != null }

        if (anyOptionsArePreorderableAndHaveBackorderDate) {
            throw ProductValidationException(
                type = PRE_ORDERABLE_CANNOT_BE_BACKORDERED,
                debugMessage = stringTranslator.get(
                    LocaleKey.ENGLISH,
                    PRE_ORDERABLE_CANNOT_BE_BACKORDERED.localizationKey,
                ),
            )
        }
    }
}

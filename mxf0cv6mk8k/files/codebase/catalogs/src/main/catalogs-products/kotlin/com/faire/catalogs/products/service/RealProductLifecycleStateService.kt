package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.brand.invoices.service.BrandInvoiceProductChangeValidator
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.prepack.service.PrePackDeactivator
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.catalogs.products.backfill.CatalogsUndeleteProductsBackfill
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.fulfillment.service.FulfilledByFaireProductOptionDeletionValidator
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.catalogs.products.sale_state.service.ProductSaleStateManager
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ApiError
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.service.ServiceException
import com.faire.webserver.exception.ServiceExceptionConverter
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val UNDELETION_STATES = setOf(SOFT_DELETED, UNPUBLISHED)

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

@Singleton
internal class RealProductLifecycleStateService @Inject internal constructor(
    private val transactor: Transactor,
    private val prePackDeactivator: PrePackDeactivator,
    private val productValidator: ProductValidator,
    private val productSaleStateManager: ProductSaleStateManager,
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
    private val productOrderabilityCountsCalculator: ProductOrderabilityCountsCalculator,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val stateChangeListener: DispatchingAfterStateChangeListener,
    private val brandInvoiceProductChangeValidator: BrandInvoiceProductChangeValidator,
    private val fulfilledByFaireProductOptionDeletionValidator: FulfilledByFaireProductOptionDeletionValidator,
    private val productChangeSourceContext: ProductChangeSourceContext,
    private val serviceExceptionConverter: ServiceExceptionConverter,
) : ProductLifecycleStateService {
    override fun updateProductStatesByToken(
        productTokens: List<Token<PRODUCT>>,
        state: Product.LifecycleState,
        source: ProductCreationSource?,
    ): Map<Token<PRODUCT>, String> {
        val errors = mutableMapOf<Token<PRODUCT>, String>()

        productChangeSourceContext.withChangeSource(source) {
            for (productToken in productTokens) {
                try {
                    transactor.callPrimary { session ->
                        val dbProduct = ProductQueries.findByToken(session, productToken)

                        updateProductLifecycleState(
                            session = session,
                            dbProduct = dbProduct,
                            state = state,
                            shouldNotifyBackInStock = !dbProduct.states.isForSale,
                            productCreationSource = source,
                        )
                        // this calls `recomputeProductSaleState` which means that it is possible that nothing is changed!

                        session.update(dbProduct)

                        productValidator.validateProductPostUpdate(
                            product = wireAdapter.toWire(dbProduct).toBrandProductUpdate(),
                            productCreationSource = source,
                        )

                        if (dbProduct.states.lifecycleState != state) {
                            errors[productToken] = "Unable to publish this product due to errors, " +
                                "please go to the product page for details."
                        }
                    }
                } catch (exception: ServiceException) {
                    errors[productToken] = exception.localizedMessage!!.let {
                        stringTranslator.get(it.localizationKey, *it.formatArgs)
                    }
                } catch (exception: Exception) {
                    errors[productToken] = exception.message ?: "Missing exception message"
                }
            }
        }

        return errors
    }

    override fun bulkUpdateProductsStatesByToken(
        updates: Map<Product.LifecycleState, List<Token<PRODUCT>>>,
        source: ProductCreationSource?,
    ): Map<Token<PRODUCT>, String> {
        var errors = mapOf<Token<PRODUCT>, String>()
        for ((lifecycleState, productTokens) in updates) {
            errors = errors + updateProductStatesByToken(productTokens, lifecycleState, source)
        }

        return errors
    }

    /**
     * Create products as inactive by default
     */
    override fun setCreatedProductLifecycleState(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        state: Product.LifecycleState?,
        source: ProductCreationSource?,
    ) {
        if (dbProduct.isCustom) {
            dbProduct.setCustomAndDeleted()
        } else {
            // TODO (Raf): change to DRAFT
            updateProductLifecycleState(
                session = session,
                dbProduct = dbProduct,
                state = state ?: UNPUBLISHED,
                shouldNotifyBackInStock = false,
                productCreationSource = source,
            )
        }
    }

    override fun updateProductLifecycleState(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        state: Product.LifecycleState,
        shouldNotifyBackInStock: Boolean,
        productCreationSource: ProductCreationSource?,
    ): ProductUpdateStatus {
        requireRequest(!dbProduct.states.isDeleted || state == SOFT_DELETED) {
            "Cannot make a SOFT_DELETED product $state"
        }

        return updateProductLifecycleStatusUnsafe(
            session,
            dbProduct,
            state,
            productCreationSource,
            shouldNotifyBackInStock,
        )
    }

    /**
     * Forcibly undeletes a product, used for [CatalogsUndeleteProductsBackfill] only.
     */
    internal fun internalUndeleteProductAsUnpublished(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductUpdateStatus = updateProductLifecycleStatusUnsafe(
        session = session,
        dbProduct = dbProduct,
        state = UNPUBLISHED,
        shouldNotifyBackInStock = false,
        productCreationSource = null,
    )

    private fun updateProductLifecycleStatusUnsafe(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        state: Product.LifecycleState,
        productCreationSource: ProductCreationSource?,
        shouldNotifyBackInStock: Boolean,
    ): ProductUpdateStatus {
        val sessionData = sessionDataProvider.get()

        val productUpdateStatus = when (state) {
            SOFT_DELETED -> {
                brandInvoiceProductChangeValidator.checkProductIsNotInBrandInvoiceWithoutOrder(session, dbProduct)
                fulfilledByFaireProductOptionDeletionValidator
                    .checkProductHasNoOptionsWithFaireInventory(session, dbProduct)
                prePackDeactivator.deleteAllPrePacksForProduct(session, dbProduct)
                dbProduct.delete()
            }
            DRAFT -> {
                val status = EntityUpdateStatus.merge(
                    dbProduct.states.makeDraft(),
                    productSaleAndOrderabilityRecomputer.recompute(
                        session = session,
                        dbProduct = dbProduct,
                        shouldNotifyBackInStock = shouldNotifyBackInStock,
                    ),
                )
                productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)
                status
            }
            PUBLISHED -> {
                val wasPublished = dbProduct.states.isPublished

                var status = EntityUpdateStatus.merge(
                    dbProduct.publishWithoutSettingFirstPurchasableAt(),
                    syncSingularProductOptionLifecycleStateWithProduct(session, dbProduct),
                    productSaleAndOrderabilityRecomputer.recompute(
                        session = session,
                        dbProduct = dbProduct,
                        shouldNotifyBackInStock = shouldNotifyBackInStock,
                    ),
                )

                if (!wasPublished) {
                    status += dbProduct.maybeSetFirstPurchasableAt(clock.currentDateTime())
                }

                status
            }
            UNPUBLISHED -> {
                val status = EntityUpdateStatus.merge(
                    dbProduct.states.unPublish(),
                    syncSingularProductOptionLifecycleStateWithProduct(session, dbProduct),
                )
                productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)
                status
            }
        }

        stateChangeListener.afterStateChange(
            session = session,
            dbProduct = dbProduct,
            newState = state,
            actionUserContext = computeActionContext(sessionData, productCreationSource),
        )

        return productUpdateStatus
    }

    /**
     * In the case of a product with a single available option, we want to enforce the product's option's
     * lifecycle state to be the same as that of the product's.
     *
     * This function will also adjust the sell state of the option, which in turn would adjust the sell state of the
     * product
     */
    private fun syncSingularProductOptionLifecycleStateWithProduct(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductUpdateStatus {
        val productOptions = dbProduct.getNonDeletedOptions()
        val optionUpdateStatuses = if (productOptions.size == 1) {
            val dbOption = productOptions.first()
            ProductOptionUpdateStatuses.from(
                dbOption.token to updateOptionLifecycleState(
                    session = session,
                    dbOption = dbOption,
                    lifecycleState = dbProduct.states.lifecycleState,
                ),
            )
        } else {
            ProductOptionUpdateStatuses.EMPTY
        }

        return ProductUpdateStatus.from(productOptionUpdates = optionUpdateStatuses)
    }

    /**
     * Call this after all changes to the product and option properties have been done,
     * since the state of the option is dependant on them.
     */
    override fun updateOptionLifecycleState(
        session: WriteSession,
        dbOption: DbCatalogProductOption,
        lifecycleState: Product.LifecycleState?,
        availableQuantity: InventoryQuantity?,
    ): ProductOptionUpdateStatus {
        val shouldNotifyBackInStock = !dbOption.states.isForSale

        if (dbOption.states.isDeleted) {
            if (lifecycleState == null) {
                return ProductOptionUpdateStatus.NoUpdates
            } else if (lifecycleState !in UNDELETION_STATES) {
                throw badRequest("Cannot make a DELETED option $lifecycleState")
            }
        }

        return when (lifecycleState) {
            DRAFT -> {
                prePackDeactivator.deactivatePrePacksWithOption(session, dbOption.token)
                dbOption.states.makeDraft()
            }
            PUBLISHED -> {
                dbOption.states.publish()
                productSaleStateManager.maybeSetPublishedOptionForSale(
                    session = session,
                    dbOption = dbOption,
                    backorderedUntilDate = dbOption.states.backorderedUntilDate?.millis,
                    shouldNotifyBackInStock = shouldNotifyBackInStock,
                    availableQuantity = availableQuantity,
                )
            }
            UNPUBLISHED -> {
                prePackDeactivator.deactivatePrePacksWithOption(session, dbOption.token)
                dbOption.states.unPublish()
            }
            SOFT_DELETED -> {
                deleteProductOptionInternal(session, dbOption)
            }
            null -> ProductOptionUpdateStatus.NoUpdates
        }
    }

    /**
     * This method handles all the side effects as if this was a [Product] update but the only change is the
     * deletion of a [ProductOption].
     *
     * Warning:
     * - This method is for deleting a [ProductOption] WITHOUT the context of it's parent [Product].
     * - DO NOT call it as part of updating a [Product], as it will recompute values on the [Product] each time.
     */
    override fun deleteProductOption(session: WriteSession, dbOption: DbCatalogProductOption): DbCatalogProductOption {
        val dbProduct = dbOption.product.accessReplicatedAsNotNull()
        if (dbProduct.getNonDeletedOptions().all { it.id == dbOption.id }) {
            throw badRequest(
                "Cannot delete ${dbOption.token} because it is the last option in ${dbOption.productToken}",
            )
        }

        deleteProductOptionInternal(session, dbOption)
        productSaleAndOrderabilityRecomputer.recompute(
            session = session,
            dbProduct = dbProduct,
            shouldNotifyBackInStock = true,
        )
        session.update(dbOption)
        session.update(dbProduct)
        session.flush()
        return dbOption
    }

    private fun deleteProductOptionInternal(session: WriteSession, dbOption: DbCatalogProductOption):
        ProductOptionUpdateStatus {
        fulfilledByFaireProductOptionDeletionValidator.checkProductOptionHasNoFaireInventory(
            session = session,
            dbProductOption = dbOption,
        )
        prePackDeactivator.deletePrePacksWithOption(session, dbOption.token)
        val deleted = dbOption.states.delete()
        brandInvoiceProductChangeValidator.checkProductOptionNotInPendingBrandInvoice(session, dbOption)
        return deleted
    }

    /**
     * We should not use deleteProductsByToken because we don't want to catch the exception for single delete.
     */
    override fun deleteProduct(productToken: Token<PRODUCT>, source: ProductCreationSource?) {
        productChangeSourceContext.withChangeSource(source) {
            transactor.callPrimary { session ->
                val dbProduct = ProductQueries.findByToken(session, productToken)
                deleteProduct(session, dbProduct)
            }
        }
    }

    override fun deleteProduct(session: WriteSession, dbProduct: DbCatalogProduct) {
        updateProductLifecycleState(
            session = session,
            dbProduct = dbProduct,
            state = SOFT_DELETED,
            shouldNotifyBackInStock = false,
            productCreationSource = null,
        )
    }

    override fun deleteProductsByToken(
        productTokens: Collection<Token<PRODUCT>>,
        productCreationSource: ProductCreationSource,
    ): Map<Token<PRODUCT>, ApiError> {
        val failures = mutableMapOf<Token<PRODUCT>, ApiError>()
        productChangeSourceContext.withChangeSource(productCreationSource) {
            transactor.runBulkOnChunkedList(productTokens) { session, productTokenChunk ->
                val dbProducts = ProductQueries.findByTokens(session, productTokenChunk)
                val chunkFailures = getProductsWithBrandInvoiceErrors(session, dbProducts)
                val productsToDelete = dbProducts.filter { !chunkFailures.containsKey(it.token) }
                for (dbProduct in productsToDelete) {
                    deleteProduct(session, dbProduct)
                }
                failures += chunkFailures
            }
        }

        return failures
    }

    private fun getProductsWithBrandInvoiceErrors(
        session: ReadSession,
        dbProducts: List<DbCatalogProduct>,
    ): Map<Token<PRODUCT>, ApiError> {
        val failuresByToken = mutableMapOf<Token<PRODUCT>, ApiError>()
        for (dbProduct in dbProducts) {
            try {
                brandInvoiceProductChangeValidator.checkProductIsNotInBrandInvoiceWithoutOrder(session, dbProduct)
                fulfilledByFaireProductOptionDeletionValidator
                    .checkProductHasNoOptionsWithFaireInventory(session, dbProduct)
            } catch (e: ProductDeletionException) {
                val apiError = serviceExceptionConverter.toApiError(e)
                logger.info(
                    "Could not delete product ${dbProduct.token}: " +
                        "${apiError.serviceErrorCode}: ${apiError.debugMessage}",
                )
                failuresByToken[dbProduct.token] = apiError
            }
        }
        return failuresByToken
    }

    @Singleton
    internal class DispatchingAfterStateChangeListener @Inject constructor(
        private val afterStateChangeListenersProvider:
        Provider<Set<ProductLifecycleStateServiceAfterChangeListener>>,
    ) : ProductLifecycleStateServiceAfterChangeListener {
        override fun afterStateChange(
            session: WriteSession,
            dbProduct: DbCatalogProduct,
            newState: Product.LifecycleState,
            actionUserContext: ProductLifecycleStateChangeEvent.ActionUserContext,
        ) {
            forEachListener { afterStateChange(session, dbProduct, newState, actionUserContext) }
        }

        private fun forEachListener(action: ProductLifecycleStateServiceAfterChangeListener.() -> Unit) {
            afterStateChangeListenersProvider.get().forEach(action)
        }
    }
}

private fun computeActionContext(
    sessionData: SessionData?,
    productCreationSource: ProductCreationSource?,
): ProductLifecycleStateChangeEvent.ActionUserContext {
    return ProductLifecycleStateChangeEvent.ActionUserContext(
        productCreatedSourceUserToken = productCreationSource?.createdByUserToken,
        currentSessionData = sessionData?.let { session ->
            ProductLifecycleStateChangeEvent.ActionUserContext.SessionData(
                userToken = session.userToken,
                impersonatorUserToken = session.impersonatorToken,
                editingAsBrandToken = session.editingAsBrandToken,
            )
        },
    )
}

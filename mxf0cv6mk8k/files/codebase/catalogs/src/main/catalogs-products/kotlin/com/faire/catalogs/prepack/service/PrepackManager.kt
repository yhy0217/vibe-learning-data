package com.faire.catalogs.prepack.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionFactory
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettings
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.prepack.metrics.PrepackManagerPhaseExecutionTimeMetric
import com.faire.catalogs.prepack.metrics.PrepackManagerPhaseExecutionTimeMetric.Labels
import com.faire.catalogs.prepack.metrics.PrepackManagerPhaseExecutionTimeMetric.Operation
import com.faire.catalogs.prepack.metrics.PrepackManagerPhaseExecutionTimeMetric.Phase
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.catalogs.products.sale_state.service.ProductSaleStateManager
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.observability.metrics.MetricTracer
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.prepack.isPrePack
import com.faire.proto.data.BatchUpdateProductCollectionsResponse
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductCollectionItem
import com.faire.service.ServiceException
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.exception.ConstraintViolationException

/**
 * This class now strictly operates on Prepacks, starter collections have been deprecated and can be removed.
 */
@Singleton
internal class PrepackManager @Inject constructor(
    private val catalogPrepackSellabilityResolver: CatalogPrepackSellabilityResolver,
    private val dbProductCollectionFactory: DbCatalogProductCollectionFactory,
    private val dbProductCollectionItemFactory: DbCatalogProductCollectionItem.Factory,
    private val dbProductPrepackSettingsFactory: DbCatalogProductPrepackSettings.Factory,
    private val transactor: Transactor,
    private val prePackDeactivator: PrePackDeactivator,
    private val wireAdapter: WireAdapter,
    private val prepackProductCollectionValidator: PrepackProductCollectionValidator,
    private val productSaleStateManager: ProductSaleStateManager,
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val stringTranslator: StringTranslator,
    private val metricTracer: MetricTracer,
) {

    fun createOrUpdatePrepack(productCollection: ProductCollection): ProductCollection {
        val operation = operationFor(productCollection)
        return tracePrepackManagerPhase(operation, Phase.TOTAL) {
            val token = tracePrepackManagerPhase(operation, Phase.TRANSACTION) {
                transactor.callPrimary { session ->
                    persistCreatedOrUpdatedPrepack(session, productCollection)
                }
            }
            tracePrepackManagerPhase(operation, Phase.POST_TRANSACTION_WORK) {
                toWireByToken(token)
            }
        }
    }

    fun createOrUpdatePrepacksBatch(
        collectionsToCreateOrUpdate: List<ProductCollection>,
        collectionsToDeleteTokens: List<String>,
    ): BatchUpdateProductCollectionsResponse {
        // Delete the prepacks that are marked for deletion
        bulkDeletePrepacks(
            prepackTokens = collectionsToDeleteTokens.map { it.toValidatedToken() },
        )

        val (prepacksToCreate, prepacksToUpdate) = collectionsToCreateOrUpdate.partition { it.token == null }

        // Create and update the prepacks that are marked for creation or update
        val createdPrepacks = bulkCreatePrepacks(prepacksToCreate)
        val updatedPrepacks = bulkUpdatePrepacks(prepacksToUpdate)

        return BatchUpdateProductCollectionsResponse(
            productCollections = createdPrepacks + updatedPrepacks,
        )
    }

    fun bulkCreatePrepacks(prepacksToCreate: List<ProductCollection>): List<ProductCollection> {
        if (prepacksToCreate.isEmpty()) return listOf()

        return tracePrepackManagerPhase(Operation.CREATE, Phase.TOTAL) {
            bulkCreateOrUpdatePrepacks(Operation.CREATE, prepacksToCreate)
        }
    }

    fun bulkUpdatePrepacks(prepacksToUpdate: List<ProductCollection>): List<ProductCollection> {
        if (prepacksToUpdate.isEmpty()) return listOf()

        return tracePrepackManagerPhase(Operation.UPDATE, Phase.TOTAL) {
            bulkCreateOrUpdatePrepacks(Operation.UPDATE, prepacksToUpdate)
        }
    }

    private fun bulkCreateOrUpdatePrepacks(
        operation: Operation,
        prepacksToCreate: List<ProductCollection>,
    ): List<ProductCollection> {
        tracePrepackManagerPhase(operation, Phase.PRE_TRANSACTION_WORK) {
            // Done in its own short transaction to keep the contended write txn below as small as possible.
            initPrepackSettingsForNewProducts(prepacksToCreate)
        }

        val tokens = tracePrepackManagerPhase(operation, Phase.TRANSACTION) {
            transactor.callPrimary { session ->
                val productTokens = prepacksToCreate.asSequence()
                    .flatMap { it.items }
                    .mapNotNullToSet { it.productToken?.toToken<PRODUCT>() }
                for (productToken in productTokens.sorted()) {
                    ProductQueries.findByTokenOrNullForUpdate(session, productToken)
                }

                // We will need to modify these options later to set their `soldInPrepacks` field.
                // When this batch update is sent by the SPE, we also have a large amount of asynchronous BumpParentEntityVersion jobs
                // floating around that try to modify the same options - this leads to a high failure rate for this transaction.
                // Grabbing a write lock early should help.
                // We don't need a lock on the prepacks being modified because this is usually the only transaction touching them.
                val productOptionTokens = prepacksToCreate.asSequence()
                    .flatMap { it.items }
                    .mapNotNull { it.productOptionToken }
                    .filterNot { it.isFakeProductOptionToken() }
                    .mapToSet { it.toToken<PRODUCT_OPTION>() }
                ProductOptionQueries.findByTokensForUpdate(session, productOptionTokens)

                val results = prepacksToCreate.map { runCatchingServiceExceptions { persistCreatedOrUpdatedPrepack(session, it) } }

                val errors = results.mapNotNull { it.exceptionOrNull() }
                when (errors.size) {
                    0 -> {} // success!
                    1 -> throw errors.first() // One failed, rethrow it.
                    else -> {
                        // Combine all of the messages into one exception, and add the remainder as suppressed exceptions.
                        val errorMessages = errors.asSequence()
                            .filterIsInstance<ServiceException>()
                            .mapNotNull { se -> se.localizedMessage?.localizationKey?.let { stringTranslator.get(it) } }
                            .joinToString()
                        throw badRequest(
                            stringTranslator.get("collection_api.errors.cannot_be_activated_batch", errorMessages),
                        ).apply {
                            for (error in errors) {
                                addSuppressed(error)
                            }
                        }
                    }
                }

                results.mapNotNull { it.getOrNull() }
            }
        }
        // While it's not great to build the response proto in a separate transaction,
        // DbCatalogProductCollection.toWire is very heavy as it builds the full Product proto.
        // This greatly increases the risk of contention, to a point where over 50% of requests failed.
        return tracePrepackManagerPhase(operation, Phase.POST_TRANSACTION_WORK) {
            toWireByTokens(tokens)
        }
    }

    private fun operationFor(productCollection: ProductCollection): Operation {
        return if (productCollection.token == null) Operation.CREATE else Operation.UPDATE
    }

    private fun <T> tracePrepackManagerPhase(
        operation: Operation,
        phase: Phase,
        block: () -> T,
    ): T {
        return metricTracer.traceWithExecutionTimeMetric(
            operation = "catalogs.prepack_manager.phase",
            metric = PrepackManagerPhaseExecutionTimeMetric,
            labels = listOf(
                Labels.OPERATION withValue operation,
                Labels.PHASE withValue phase,
            ),
            resource = "PrepackManager.${operation.name}.${phase.name}",
            context = mapOf(
                "catalogs.prepack_manager.operation" to operation.name,
                "catalogs.prepack_manager.phase" to phase.name,
            ),
        ) { block() }
    }

    fun bulkDeletePrepacks(prepackTokens: List<Token<PREPACK>>) {
        if (prepackTokens.isEmpty()) return

        return transactor.callPrimary { session ->
            val dbPrepacks = ProductCollectionQueries.findAllByTokens(session, prepackTokens)
            for (dbPrepack in dbPrepacks) {
                deletePrepackInternal(session, dbPrepack)
            }
        }
    }

    private fun deletePrepackInternal(session: WriteSession, dbPrepack: DbCatalogProductCollection) {
        dbPrepack.modifyState(DELETED)
        session.update(dbPrepack)

        val activeProductOptions = dbPrepack.getActiveItems()
            .filter { it.hasProductOption() }
            .map { it.productOption }

        for (dbProductOption in activeProductOptions) {
            prePackDeactivator.updateSoldInPrePacksFlag(session, dbProductOption, dbPrepack.id)
        }

        recomputeProductAndOptionsState(session, dbPrepack)
    }

    @Trace
    fun validatePrepackInternal(collection: ProductCollection) {
        require(collection.type == ProductCollection.Type.PREPACK)
        prepackProductCollectionValidator.validate(collection)
    }

    private fun persistCreatedOrUpdatedPrepack(
        session: WriteSession,
        collection: ProductCollection,
    ): Token<PREPACK> {
        require(collection.type == ProductCollection.Type.PREPACK)
        requireNotNull(collection.brandToken) { "Brand token is required" }

        validatePrepackInternal(collection)

        val dbProductCollection = if (collection.token != null) {
            updatePrepack(session, collection)
        } else {
            createPrepack(session, collection)
        }

        recomputeProductAndOptionsState(session, dbProductCollection)

        return dbProductCollection.token
    }

    private fun toWireByToken(token: Token<PREPACK>): ProductCollection {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(ProductCollectionQueries.findByToken(session, token))
        }
    }

    private fun toWireByTokens(tokens: List<Token<PREPACK>>): List<ProductCollection> {
        if (tokens.isEmpty()) return listOf()
        return transactor.callPrimaryReadOnly { session ->
            val dbCollections = ProductCollectionQueries.findAllByTokens(session, tokens)
            val byToken = dbCollections.associateBy { it.token }
            tokens.map { wireAdapter.toWire(byToken.getValue(it)) }
        }
    }

    private fun recomputeProductAndOptionsState(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
    ) {
        val items = dbProductCollection.getActiveItems()
        if (items.isEmpty()) return
        val dbProduct = items.first().product ?: return

        val isPrepackPublished = dbProductCollection.state == PUBLISHED

        for (dbOption in items.map { it.productOption }) {
            // A non-PUBLISHED prepack does not have any affect on options. If it's DELETED or DRAFT, the
            // options can be in whatever state they want. If the prepack is PUBLISHED, but the options are not
            // (say, "discontinued" == UNPUBLISHED), we do not want to toggle sales states ("discontinued" is a
            // manual action by the brand, so don't automatically toggle the option back).
            if (!isPrepackPublished && dbOption.states.isPublished) {
                productSaleStateManager.maybeSetPublishedOptionForSale(
                    session = session,
                    dbOption = dbOption,
                    backorderedUntilDate = dbOption.states.backorderedUntilDate?.millis,
                    shouldNotifyBackInStock = !dbOption.states.isForSale,
                )
                session.update(dbOption)
            }
        }
        productSaleAndOrderabilityRecomputer.recompute(
            session = session,
            dbProduct = dbProduct,
            shouldNotifyBackInStock = !dbProduct.states.isForSale,
        )
        productBrandAvailabilityManager.recomputeProductAvailability(session, dbProduct)
        session.update(dbProduct)
    }

    private fun createPrepack(session: WriteSession, productCollection: ProductCollection): DbCatalogProductCollection {
        val dbProductCollection = dbProductCollectionFactory.createPrepack(
            session = session,
            productCollection = productCollection,
        )
        syncItems(session, dbProductCollection, productCollection.items)
        updateItemOptionIndividualSaleStatus(session, dbProductCollection)
        setProductCollectionPreorderability(session, dbProductCollection)

        return session.update(dbProductCollection)
    }

    /**
     * Ensures a [DbCatalogProductPrepackSettings] row exists for every product getting a new prepack
     * in this batch. Safe to run separately from the main prepack write: an absent row already means
     * "default behaviour applies" (see [DbCatalogProductPrepackSettings] KDoc).
     */
    private fun initPrepackSettingsForNewProducts(prepacksToCreate: List<ProductCollection>) {
        val productTokens = prepacksToCreate
            .filter { it.token == null }
            .mapNotNullToSet { it.items.firstOrNull()?.productToken?.toToken<PRODUCT>() }
        if (productTokens.isEmpty()) return

        transactor.callPrimary { session ->
            for (productToken in productTokens) {
                if (ProductPrepackSettingsQueries.findByProductToken(session, productToken) != null) continue
                try {
                    dbProductPrepackSettingsFactory.create(
                        session = session,
                        productToken = productToken,
                        enableOpenSizingForUnpublishedPrePacks = false,
                    )
                } catch (e: Exception) {
                    // Tolerate the rare race where a concurrent caller inserted the row between our SELECT and INSERT.
                    if (e is ConstraintViolationException || e.cause is ConstraintViolationException) continue
                    throw e
                }
            }
        }
    }

    private fun updatePrepack(
        session: WriteSession,
        productCollection: ProductCollection,
    ): DbCatalogProductCollection {
        val dbProductCollection = dbProductCollectionFactory.updatePrepack(
            session = session,
            dbProductCollection = ProductCollectionQueries.findByToken(session, productCollection.token!!.toToken()),
            productCollection = productCollection,
        )

        syncItems(session, dbProductCollection, productCollection.items)
        updateItemOptionIndividualSaleStatus(session, dbProductCollection)
        setProductCollectionPreorderability(session, dbProductCollection)

        session.update(dbProductCollection)
        return dbProductCollection
    }

    private fun setProductCollectionPreorderability(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
    ) {
        dbProductCollection.hasPreorders = dbProductCollection.getActiveItems().any { item ->
            item.productOption.orderability.isPreorder()
        }
    }

    /**
     * When a prepack is created or updated, we need to ensure the items in that prepack are not for individual sale by
     * having the soldInPrePacks flag set. We also need to ensure those options are not for sale in any non-prepack
     * collections
     */
    private fun updateItemOptionIndividualSaleStatus(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
    ) {
        setSoldInPrePacksFlag(session, dbProductCollection)
    }

    /** Set the sold_in_pre_packs flag on all options in a collection (when a collection is created or updated) */
    private fun setSoldInPrePacksFlag(session: WriteSession, dbProductCollection: DbCatalogProductCollection) {
        for (dbOption in dbProductCollection.getActiveItems().map { it.productOption }) {
            if (dbProductCollection.isActive && catalogPrepackSellabilityResolver.isSellable(session, dbProductCollection)) {
                dbOption.orderability.soldInPrePacks = true
            } else {
                prePackDeactivator.updateSoldInPrePacksFlag(session, dbOption, dbProductCollection.id)
            }
            session.update(dbOption)
        }
    }

    private fun syncItems(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
        items: List<ProductCollectionItem>,
    ) {
        for (item in items) {
            require(!item.isPrePack()) { "Prepacks cannot contain other prepacks." }
            require(!item.productOptionToken!!.isFakeProductOptionToken()) { "Items must have valid option tokens." }
        }
        // First remove local items not present in items.
        removeItems(session, dbProductCollection, items)
        // Then create or update items.
        createOrUpdateItems(session, dbProductCollection, items)

        dbProductCollection.setPrepackStructure()
    }

    private fun createOrUpdateItems(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
        items: List<ProductCollectionItem>,
    ) {
        for ((index, item) in items.withIndex()) {
            val ordering = index + 1
            val existingItem = dbProductCollection.items.firstOrNull {
                it.hasProductOption() && itemMatches(session, it, item)
            }

            if (existingItem != null) {
                existingItem.quantity = item.quantity!!
                existingItem.ordering = ordering
                session.update(existingItem)
            } else {
                val quantity = item.quantity ?: 1
                addProductOption(session, dbProductCollection, item, quantity, ordering)
            }
        }
    }

    private fun addProductOption(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
        item: ProductCollectionItem,
        quantity: Long,
        ordering: Int?,
    ) {
        val productOption = ProductOptionQueries.findByToken(session, item.productOptionToken!!.toToken())
        val dbProductCollectionItem = dbProductCollectionItemFactory.create(
            session = session,
            collection = dbProductCollection,
            productOption = productOption,
            quantity = quantity,
            ordering = ordering,
        )
        dbProductCollection.addItems(listOf(dbProductCollectionItem))
    }

    private fun removeItems(
        session: WriteSession,
        dbProductCollection: DbCatalogProductCollection,
        items: List<ProductCollectionItem>,
    ) {
        val activeItems = dbProductCollection.getActiveItems()
        if (activeItems.isEmpty()) return

        val toBeRemoved = mutableSetOf<Token<PREPACK_ITEM>>()
        for (dbItem in activeItems) {
            val exists = items.any { itemMatches(session, dbItem, it) }
            if (!exists) {
                toBeRemoved.add(dbItem.token)
                if (dbItem.hasProductOption()) {
                    prePackDeactivator.updateSoldInPrePacksFlag(
                        session,
                        dbItem.productOption,
                        dbProductCollection.id,
                    )
                }
            }
        }

        if (toBeRemoved.isEmpty()) return
        dbProductCollection.removeItems(session, toBeRemoved)
    }

    private fun itemMatches(
        session: ReadSession,
        dbItem: DbCatalogProductCollectionItem,
        item: ProductCollectionItem,
    ): Boolean {
        if (dbItem.token.id != item.token) {
            return false
        }

        return item.productOptionToken == dbItem.productOptionToken!!.id
    }
}

private inline fun <R> runCatchingServiceExceptions(block: () -> R): Result<R> {
    return try {
        Result.success(block())
    } catch (e: ServiceException) {
        Result.failure(e)
    }
}

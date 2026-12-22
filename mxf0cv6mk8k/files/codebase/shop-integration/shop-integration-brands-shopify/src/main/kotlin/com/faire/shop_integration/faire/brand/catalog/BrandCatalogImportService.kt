package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.requireRequest
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.flatMapToSet
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailRecipientData
import com.faire.email.EmailTemplate
import com.faire.email.OutgoingEmailSender
import com.faire.metrics.MetricsClient
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.shopify.ShopifyProduct.Status
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint.FAIRE_PUSH
import com.faire.retailers.internal_service.BrandCatalogImportSuccessfulV2
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHARED_FAIRE_PRODUCT_IDEMPOTENCE_PREFIX_260917
import com.faire.settings.ShopifyProductImportSetting.ENABLE_FAIRE_PRODUCT_RECREATION_PAST_DELETED_PRODUCT_261202
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CANCELLED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CREATED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.ENTITY_RESOLUTION
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.FAILED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PULLED_FROM_SHOPIFY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PULLING_FROM_SHOPIFY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PUSHING_TO_FAIRE
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.RETRY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.STARTED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.SUCCEEDED
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_SELECTION_TYPE_UNKNOWN
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Path
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionRecorder
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.faire.brand.catalog.sync.DuplicateVariationValuesDetector
import com.faire.shop_integration.faire.brand.catalog.sync.FaireProductCreationHelper
import com.faire.shop_integration.faire.brand.catalog.sync.FaireProductIdempotenceTokenResolver
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.replication.EnsureProductReplicationToShopIntegrationService
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfo
import com.faire.shop_integration.link.brand.preorder_sync.PreorderClassifiedProductOptionPersistor
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullerService
import com.faire.shop_integration.syncpos.shopify.product.JobSource
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
private val slowLogger = SlowLogger(logger)

private const val MAX_PRODUCT_IDS_TO_LOG = 100

@Singleton
internal class BrandCatalogImportService @Inject internal constructor(
    private val transactor: Transactor,
    private val outgoingEmailSender: OutgoingEmailSender,
    private val shopifyToFaireProductConverter: ShopifyToFaireProductConverter,
    private val shopifyProductPullerService: ShopifyProductPullerService,
    private val posLinkScoping: PosLinkScoping,
    private val brandLinkScoping: BrandLinkScoping,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val jobPublisher: JobPublisher,
    private val metricsClient: MetricsClient,
    private val dbBrandCatalogImportFactory: DbBrandCatalogImport.Factory,
    private val brandLinkDefaultUserInfoFactory: DbBrandLinkDefaultUserInfo.Factory,
    private val wireAdapter: WireAdapter,
    private val faireProductImagePusher: FaireProductImagePusher,
    private val faireProductCreationHelper: FaireProductCreationHelper,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val ensureProductReplicationService: EnsureProductReplicationToShopIntegrationService,
    private val settings: Settings,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val outcomeRecorder: BrandCatalogImportOutcomeRecorder,
    private val preorderClassifiedProductOptionPersistor: PreorderClassifiedProductOptionPersistor,
) {

    fun getCatalogImports(brandToken: Token<BRAND>, maxResults: Int): List<BrandCatalogImport> {
        return transactor.callReplicaReadOnly { session ->
            // Find by brand token to find imports for unlinked brands
            BrandCatalogImportQueries.findNonExpiredByBrandTokenSortedByMostRecent(session, brandToken, maxResults).map {
                wireAdapter.toWire(it)
            }
        }
    }

    fun createCatalogImport(
        validatedCatalogImportRequest: ValidatedCatalogImportRequest,
        userToken: Token<USER>,
    ): BrandCatalogImport {
        requireRequest(brandLinkScoping.linkState == BrandLinkState.LINKED) {
            "Cannot create catalog import in ${brandLinkScoping.linkState}"
        }

        val createdCatalogImport = createNewCatalogImport(validatedCatalogImportRequest, userToken)
        publishCatalogImportJob(createdCatalogImport.token!!.toToken())

        return createdCatalogImport
    }

    private fun publishCatalogImportJob(catalogImportToken: Token<FAIRE_SYNC_CATALOG_IMPORT>) {
        check(brandLinkScoping.linkState == BrandLinkState.LINKED)
        jobPublisher.publish(
            job = BrandCatalogImportJob(
                identifierToken = brandLinkScoping.brandLinkToken,
                importToken = catalogImportToken,
            ),
        )
    }

    /**
     * This fetches the products to be imported. It filters out products that are not valid for import.
     * Depending on the product selection type, it requires a different set of parameters to be passed.
     *   - PRODUCT_TAGS -> productTags
     *   - PRODUCT_IDS -> productIds
     *   - PRODUCT_VARIANT_IDS -> productOptionIds
     *
     * It only returns selectedPosProductOptionIds if the product selection type is PRODUCT_VARIANT_IDS.
     */
    fun fetchProductsToImportData(
        session: ReadSession,
        productSelectionType: ProductSelectionType,
        posLinkId: Id<DbPosLink>,
        productTags: Set<String> = setOf(),
        productIds: Set<String> = setOf(),
        productOptionIds: Set<String> = setOf(),
    ): ProductsToImportData {
        val (allPosProductIds, selectedPosProductOptionIds) = when (productSelectionType) {
            PRODUCT_TAGS -> {
                val posProductIds = PosProductQueries.findActiveIdsToImportByTagsAndPosLink(
                    session = session,
                    posLinkId = posLinkId,
                    tags = productTags,
                    excludingStatuses = SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
                )
                Pair(posProductIds, null)
            }
            PRODUCT_IDS -> {
                val posProductIds = PosProductQueries.findActiveIdsToImportByExternalIdsAndPosLink(
                    session = session,
                    posLinkId = posLinkId,
                    externalIds = productIds,
                    excludingStatuses = SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
                )
                Pair(posProductIds, null)
            }
            PRODUCT_VARIANT_IDS -> {
                val posOptionIdsByProductIds = PosProductOptionQueries.findProductAndOptionIdsToImportByOptionExternalIds(
                    session = session,
                    posLinkId = posLinkId,
                    externalIds = productOptionIds,
                    excludingProductStatuses = SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
                )
                Pair(posOptionIdsByProductIds.keys, posOptionIdsByProductIds)
            }
            ALL_PRODUCTS -> {
                val posProductIds = PosProductQueries.findActiveIdsToImportByPosLink(
                    session = session,
                    posLinkId = posLinkId,
                    excludingStatuses = SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
                )
                Pair(posProductIds, null)
            }
            PRODUCT_SELECTION_TYPE_UNKNOWN -> throw IllegalStateException(
                "Invalid catalog import product selection type $productSelectionType",
            )
        }

        return ProductsToImportData(
            totalProductsCount = allPosProductIds.size,
            validPosProductIds = getFinalPosProductIdsForImport(session, posLinkId, allPosProductIds),
            selectedPosProductOptionIds = selectedPosProductOptionIds,
        )
    }

    private fun getFinalPosProductIdsForImport(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        allPosProductIds: Collection<Id<DbPosProduct>>,
    ): Collection<Id<DbPosProduct>> {
        val brandToken = transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)
            dbBrandLink?.faire_brand?.token
        }

        val shouldImportProductsWithValidationErrors = if (brandToken != null) {
            productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrand(brandToken)
        } else {
            false
        }

        return if (shouldImportProductsWithValidationErrors) {
            // brands with product auto sync enabled can import products with validation errors, they are imported as draft.
            allPosProductIds
        } else {
            ShopifyPosProductValidationResultsQueries.findValidByPosProductIds(session, allPosProductIds.toSet())
        }
    }

    fun importInBrandLinkScope(importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>, refreshLockOrThrow: (() -> Unit) = {}) {
        val importId = transactor.callPrimaryReadOnly { session ->
            BrandCatalogImportQueries.findByToken(session, brandLinkScoping.brandLinkId, importToken).id
        }

        posLinkScoping.inTokenScopedContext(brandLinkScoping.posLinkToken, false) {
            importInPosLinkScope(importToken, importId, refreshLockOrThrow)
        }
    }

    fun expireImport(importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>) {
        transactor.callPrimary { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(session, brandLinkScoping.brandLinkId, importToken)

            if (dbImport.isExpirable()) {
                dbImport.markExpired()
            }
        }
    }

    fun markFailedBeforeSendingToDLQ(importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>) {
        val (importId, state) = transactor.callReplicaReadOnly { session ->
            val dbCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkScoping.brandLinkId, importToken)
            Pair(dbCatalogImport.id, dbCatalogImport.state)
        }
        val failurePoint = BrandCatalogImportDlqFailurePointResolver.resolve(state) ?: return
        outcomeRecorder.markFailed(
            importId = importId,
            apiFailure = ApiFailure(
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                message = "All retries failed, message sent to DLQ",
            ),
            failurePoint = failurePoint,
        )
    }

    private fun createNewCatalogImport(
        validatedCatalogImportRequest: ValidatedCatalogImportRequest,
        userToken: Token<USER>,
    ): BrandCatalogImport {
        return transactor.callPrimary { session ->
            val unfinishedCount = BrandCatalogImportQueries.countUnfinishedImports(session, brandLinkScoping.brandLinkId)
            requireRequest(unfinishedCount == 0L) {
                "Can not create import. $unfinishedCount imports are pending."
            }

            val dbBrandCatalogImport = dbBrandCatalogImportFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkScoping.brandLinkId),
                catalogImportRequest = validatedCatalogImportRequest,
                userToken = userToken,
            )
            wireAdapter.toWire(dbBrandCatalogImport)
        }
    }

    private fun importInPosLinkScope(
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        importId: Id<DbBrandCatalogImport>,
        refreshLockOrThrow: (() -> Unit),
    ) {
        if (getImportState(importId) in setOf(CREATED, RETRY)) {
            startImport(importId)
        }
        if (getImportState(importId) in setOf(STARTED, PULLING_FROM_SHOPIFY)) {
            pullProductsFromShopify(importId, refreshLockOrThrow)
        }
        if (getImportState(importId) in setOf(PULLED_FROM_SHOPIFY, PUSHING_TO_FAIRE)) {
            pushProductsToFaire(importId, refreshLockOrThrow)
        }
        when (val state = getImportState(importId)) {
            SUCCEEDED, FAILED, CANCELLED -> {
                logger.info("Finished import $importToken in $state")
            }
            ENTITY_RESOLUTION -> {
                logger.error("Import $importToken is in ENTITY_RESOLUTION, which only the scalable import pipeline handles")
            }
            RETRY -> {
                // Likely got manually retried before this instance finished. Let the retry run and finish me
                logger.error("RETRY requested before job could be finished")
            }
            else -> {
                // uhh, Houston we have a problem!
                throw IllegalStateException("import state was modified externally; current state = $state")
            }
        }
    }

    private fun getImportState(importId: Id<DbBrandCatalogImport>): BrandCatalogImport.BrandCatalogImportState {
        return transactor.callPrimaryReadOnly { session ->
            session.load(importId).state
        }
    }

    private fun startImport(
        importId: Id<DbBrandCatalogImport>,
    ) {
        if (isCancelled(importId)) {
            return
        }

        markStarted(importId)
    }

    private fun pullProductsFromShopify(
        importId: Id<DbBrandCatalogImport>,
        refreshLockOrThrow: (() -> Unit),
    ) {
        if (isCancelled(importId)) {
            return
        }

        markPullingFromShopify(importId)
        logger.info { "Pulling products from Shopify [$importId]" }

        shopifyProductPullerService.synchronizeProductDeletesSinceLastSyncTime(
            posLinkToken = posLinkScoping.posLinkToken,
            lockRefreshLambda = refreshLockOrThrow,
        )
        refreshLockOrThrow()

        val job = ShopifyProductPullerJob(
            identifierToken = posLinkScoping.posLinkToken,
            source = JobSource.CATALOG_IMPORT,
        )
        shopifyProductPullerService.synchronizeProductCreatesAndUpdatesSinceLastSyncTime(
            posLinkId = posLinkScoping.posLinkId,
            posLinkToken = posLinkScoping.posLinkToken,
            job = job,
            lockRefreshLambda = refreshLockOrThrow,
        )

        if (isCancelled(importId)) {
            // if job was cancelled while pulling products from shopify, then return w/o advancing the state.
            logger.info {
                "Import [$importId] cancelled while pulling products from shopify. Skipping PULLED_FROM_SHOPIFY"
            }
            return
        }

        markPulledFromShopify(importId)
    }

    private fun pushProductsToFaire(importId: Id<DbBrandCatalogImport>, refreshLockOrThrow: () -> Unit) {
        if (isCancelled(importId)) {
            return
        }

        // Search which pos product and pos product options should be imported.
        // Filter out invalid products and products that had any options matched.
        val (posOptionIdsByProductIdToImport, importToken) = transactor.callPrimary { session ->
            val dbBrandCatalogImport = session.load(importId)
            val dbBrandLink = dbBrandCatalogImport.brand_link
            val dbPosLink = dbBrandLink.pos_link
            val productsToImportData = fetchProductsToImportData(
                session = session,
                productSelectionType = dbBrandCatalogImport.productSelectionType,
                posLinkId = dbPosLink.id,
                productTags = dbBrandCatalogImport.product_tags.toSet(),
                productIds = dbBrandCatalogImport.productIds.toSet(),
                productOptionIds = dbBrandCatalogImport.productOptionIds.toSet(),
            )

            val allPosOptionIdsByProductId = PosProductOptionQueries.findIdsByProductIds(
                session = session,
                posLinkId = dbPosLink.id,
                productIds = productsToImportData.validPosProductIds,
            )
            val posOptionIdsByProductId = productsToImportData.selectedPosProductOptionIds ?: allPosOptionIdsByProductId
            // Filter out POS product options that already have a match
            val matchedPosProductOptionIds = BrandProductOptionMatchQueries.findPosOptionIdsWithNonDeletedMatches(
                session = session,
                brandLinkId = dbBrandLink.id,
                posOptionIds = allPosOptionIdsByProductId.flatMap { it.value },
            )
            // Filter out POS products for which any options already have a match (no new options are imported)
            val deduplicationResult = BrandCatalogImportDeduplicationResolver.resolve(
                allPosOptionIdsByProductId = allPosOptionIdsByProductId,
                posOptionIdsByProductId = posOptionIdsByProductId,
                matchedPosProductOptionIds = matchedPosProductOptionIds,
            )

            dbBrandCatalogImport.total_products_count = productsToImportData.totalProductsCount.toLong()
            dbBrandCatalogImport.validatedProductsCount = productsToImportData.validPosProductIds.size
            dbBrandCatalogImport.deduplicatedProductsCount = deduplicationResult.newPosProductIds.size
            dbBrandCatalogImport.duplicatedProductsCount = deduplicationResult.duplicatedPosProductIds.size
            dbBrandCatalogImport.duplicatedProductVariantsCount = deduplicationResult.duplicatedProductVariantsCount
            session.save(dbBrandCatalogImport)

            val posOptionIdsByProductIdToImport = posOptionIdsByProductId.filterKeys {
                deduplicationResult.newPosProductIds.contains(it)
            }

            Pair(posOptionIdsByProductIdToImport, dbBrandCatalogImport.token)
        }

        markPushingToFaire(importId)
        resetFailedProductCounts(importId)

        val pushFailures = mutableListOf<FaireProductPushResult.Failure>()
        val matchPersistFailures = mutableListOf<FaireProductPushResult.MatchPersistFailed>()

        // Sort isn't strictly necessary but it makes chunk composition deterministic which prevents test flake
        val entriesToImport = posOptionIdsByProductIdToImport.entries.sortedBy { it.key }

        entriesToImport.chunked(PRODUCT_PROCESSING_BATCH_SIZE).forEach { chunk ->
            if (isCancelled(importId)) return
            refreshLockOrThrow()

            val creationResults = chunk.map { (posProductId, posProductOptionIds) ->
                createFaireProduct(posProductId, posProductOptionIds, importId, importToken)
            }

            forceProductOptionReplication(
                optionTokens = creationResults
                    .filterIsInstance<ProductCreationResult.Success>()
                    .flatMapToSet { creationResult ->
                        liveFaireOptions(creationResult.createdProduct).mapToSet { it.token!!.toToken() }
                    },
            )

            val productPushResults = creationResults.map { result ->
                when (result) {
                    is ProductCreationResult.Success -> {
                        persistProductMatchAfterReplication(importId, result)
                    }
                    is ProductCreationResult.Skip -> FaireProductPushResult.Skip
                    is ProductCreationResult.Failure -> result.pushResult
                }
            }

            val chunkPushFailures = productPushResults.filterIsInstance<FaireProductPushResult.Failure>()
            val chunkMatchPersistFailures = productPushResults.filterIsInstance<FaireProductPushResult.MatchPersistFailed>()
            pushFailures += chunkPushFailures
            matchPersistFailures += chunkMatchPersistFailures

            if (chunkPushFailures.isNotEmpty() || chunkMatchPersistFailures.isNotEmpty()) {
                transactor.callPrimary { session ->
                    val dbBrandCatalogImport = session.load(importId)
                    dbBrandCatalogImport.failedProductsCount += chunkPushFailures.size + chunkMatchPersistFailures.size
                    dbBrandCatalogImport.failedProductVariantsCount += chunkPushFailures.sumOf { it.variantsCount } +
                        chunkMatchPersistFailures.sumOf { it.variantsCount }
                    session.save(dbBrandCatalogImport)
                }
            }
        }

        if (matchPersistFailures.isNotEmpty()) {
            logger.warn(
                message = "Pushed ${matchPersistFailures.size} products to Faire but failed to persist their matches in shop-integration.",
                metadata = mapOf(
                    "posProductIds" to matchPersistFailures.map { it.shopifyProductId }.take(MAX_PRODUCT_IDS_TO_LOG),
                ),
            )
        }

        if (pushFailures.isNotEmpty()) {
            logger.error(
                message = "Failed to push ${pushFailures.size} products to Faire.",
                metadata = mapOf("posProductIds" to pushFailures.map { it.shopifyProductId }.take(MAX_PRODUCT_IDS_TO_LOG)),
            )
            markFailed(importId, pushFailures)
            return
        }

        markSucceededIfNotCancelled(importId)
    }

    private fun createFaireProduct(
        posProductId: Id<DbPosProduct>,
        posProductOptionIds: List<Id<DbPosProductOption>>,
        importId: Id<DbBrandCatalogImport>,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    ): ProductCreationResult {
        val duplicatedVariationEntry = DuplicateVariationValuesDetector.findDuplicatedVariationEntry(
            computeVariationMap(posProductId, posProductOptionIds),
        )
        if (duplicatedVariationEntry != null) {
            slowLogger.warn(
                key = DUPLICATE_VARIATION_VALUES_SLOW_LOG_KEY,
                messageSupplier = { "Skipping product push to Faire due to duplicate variation values" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "posProductId" to posProductId,
                        "importToken" to importToken,
                        "variationName" to (duplicatedVariationEntry.name ?: ""),
                    )
                },
            )
            return ProductCreationResult.Skip
        }

        return FaireProductIdempotenceTokenResolver.createSkippingDeletedFaireProducts(
            posProductId = posProductId,
            isSkippingDeletedFaireProductsEnabled = isSkippingDeletedFaireProductsEnabled(),
            createWithDeletedFaireProductsSkipped = { deletedFaireProductsSkipped ->
                createFaireProductForIdempotencePrefix(
                    posProductId = posProductId,
                    posProductOptionIds = posProductOptionIds,
                    importId = importId,
                    importToken = importToken,
                    deletedFaireProductsSkipped = deletedFaireProductsSkipped,
                )
            },
            deletedFaireProductToken = { result ->
                (result as? ProductCreationResult.Success)?.createdProduct
                    ?.takeIf { it.lifecycleState == SOFT_DELETED }
                    ?.token
            },
        )
    }

    private fun isSkippingDeletedFaireProductsEnabled(): Boolean {
        val brandToken = brandLinkScoping.faireBrandToken
        return settings.get(brandToken, ENABLE_SHARED_FAIRE_PRODUCT_IDEMPOTENCE_PREFIX_260917) &&
            settings.get(brandToken, ENABLE_FAIRE_PRODUCT_RECREATION_PAST_DELETED_PRODUCT_261202)
    }

    private fun createFaireProductForIdempotencePrefix(
        posProductId: Id<DbPosProduct>,
        posProductOptionIds: List<Id<DbPosProductOption>>,
        importId: Id<DbBrandCatalogImport>,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        deletedFaireProductsSkipped: Int,
    ): ProductCreationResult {
        val idempotenceTokenPrefix = resolveIdempotenceTokenPrefix(posProductId, importToken, deletedFaireProductsSkipped)
        val imagePushResult = pushShopifyProductImagesToFaire(
            shopifyProductId = posProductId,
            shopifyProductOptionIds = posProductOptionIds,
            idempotenceTokenPrefix = idempotenceTokenPrefix,
        )
        val conversionResult = convertShopifyToFaireProduct(
            dbShopifyPosProductId = posProductId,
            dbShopifyPosOptionIds = posProductOptionIds,
            importId = importId,
            imagePushResult = imagePushResult,
            idempotencePrefix = idempotenceTokenPrefix,
        )

        return when (conversionResult) {
            is ShopifyToFaireProductConverter.ConversionResult.Success ->
                pushProductToFaire(posProductId, conversionResult)

            is ShopifyToFaireProductConverter.ConversionResult.Skip -> {
                logger.info(
                    message = "Skipping product push to Faire: ${conversionResult.message} " +
                        "[DbPosProduct.id = $posProductId]",
                    metadata = mapOf("importToken" to importToken),
                )
                ProductCreationResult.Skip
            }

            is ShopifyToFaireProductConverter.ConversionResult.Failure ->
                ProductCreationResult.Failure(
                    FaireProductPushResult.Failure.UnableToConvertProduct(
                        message = conversionResult.message,
                        shopifyProductId = posProductId,
                        variantsCount = conversionResult.productVariantsCount,
                    ),
                )
        }
    }

    /**
     * The POS-product derived prefix is the one the product auto-creation job uses, so sharing it lets catalogs
     * collapse a concurrent import and auto-creation of the same product. It also makes the prefix stable across
     * imports of the same POS product, which is why it is gated per brand.
     */
    private fun resolveIdempotenceTokenPrefix(
        posProductId: Id<DbPosProduct>,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        deletedFaireProductsSkipped: Int,
    ): String {
        if (!settings.get(brandLinkScoping.faireBrandToken, ENABLE_SHARED_FAIRE_PRODUCT_IDEMPOTENCE_PREFIX_260917)) {
            return importToken.id
        }

        return transactor.callPrimaryReadOnly { session ->
            FaireProductIdempotenceTokenResolver.getIdempotenceTokenPrefix(
                session = session,
                posProductId = posProductId,
                deletedFaireProductsSkipped = deletedFaireProductsSkipped,
            )
        }
    }

    private fun pushShopifyProductImagesToFaire(
        shopifyProductId: Id<DbPosProduct>,
        shopifyProductOptionIds: Collection<Id<DbPosProductOption>>,
        idempotenceTokenPrefix: String,
    ): ImagePushResult {
        return faireProductImagePusher.pushShopifyProductImagesToFaire(
            shopifyProductId = shopifyProductId,
            shopifyProductOptionIds = shopifyProductOptionIds.mapToSet { it },
            idempotenceTokenPrefix = idempotenceTokenPrefix,
            onFirstImageMissing = {
                metricsClient.incrementCounter(CATALOG_IMPORT_PRODUCT_FIRST_IMAGE_MISSING_METRICS)
            },
            onAnyImageMissing = { imageDataForImport, imageTokensByExternalId ->
                metricsClient.increaseCounter(
                    identifier = CATALOG_IMPORT_PRODUCT_TOTAL_IMAGE_MISSING_METRICS,
                    value = imageDataForImport.size - imageTokensByExternalId.size,
                )
                metricsClient.incrementCounter(CATALOG_IMPORT_PRODUCT_ANY_IMAGE_MISSING_METRICS)
            },
            onAllImagesMissing = {
                metricsClient.incrementCounter(CATALOG_IMPORT_PRODUCT_ALL_IMAGES_MISSING_METRICS)
            },
        )
    }

    private fun computeVariationMap(
        posProductId: Id<DbPosProduct>,
        posProductOptionIds: Collection<Id<DbPosProductOption>>,
    ): ProductVariationMap? {
        return transactor.callReplicaReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val posOptionsToCreate = dbPosProduct.options.filter { it.id in posProductOptionIds && !it.deleted }
            if (posOptionsToCreate.isEmpty()) {
                return@callReplicaReadOnly null
            }
            shopifyToFaireProductConverter.computeVariationMapAndNames(
                session = session,
                variationOrderings = dbPosProduct.variation_orderings,
                options = posOptionsToCreate,
            ).variationMap
        }
    }

    private fun convertShopifyToFaireProduct(
        dbShopifyPosProductId: Id<DbPosProduct>,
        dbShopifyPosOptionIds: Collection<Id<DbPosProductOption>>,
        importId: Id<DbBrandCatalogImport>,
        imagePushResult: ImagePushResult,
        idempotencePrefix: String,
    ): ShopifyToFaireProductConverter.ConversionResult {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            val dbPosProduct = session.load(dbShopifyPosProductId)
            val dbBrandCatalogImport = session.load(importId)
            shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                session = session,
                dbPosProduct = dbPosProduct,
                dbPosProductOptionIds = dbShopifyPosOptionIds,
                productCreationLifecycleState = dbBrandCatalogImport.productCreationLifecycleState,
                idempotencePrefix = idempotencePrefix,
                imagePushResult = imagePushResult,
                dbPriceConversionSetting = dbBrandCatalogImport.price_conversion_settings,
                caseSize = dbBrandCatalogImport.default_case_size ?: dbBrandLink.defaultCaseSize.toLong(),
                minOrderQuantity = dbBrandCatalogImport.default_min_order_quantity
                    ?: dbBrandLink.defaultMinOrderQuantity.toLong(),
                taxonomyTypeToken = dbBrandCatalogImport.default_taxonomy_type_token,
            )
        }
    }

    private fun pushProductToFaire(
        shopifyProductId: Id<DbPosProduct>,
        conversionResult: ShopifyToFaireProductConverter.ConversionResult.Success,
    ): ProductCreationResult {
        logger.info(
            message = "Pushing product to Faire [DbPosProduct.id = $shopifyProductId]",
            metadata = mapOf("shopifyProductId" to shopifyProductId),
        )

        val brandToken = brandLinkScoping.faireBrandToken

        return try {
            val createInternalProductResponse = faireProductCreationHelper.pushProductToFaireAndMaybeFallbackToDraft(
                posProductId = shopifyProductId,
                product = conversionResult.product,
                brandToken = brandToken,
                posProductUpdatedAt = conversionResult.posProductUpdatedAt,
            )
            val outOfStockPolicyResolution = conversionResult.outOfStockPolicyResolution
            if (outOfStockPolicyResolution != null) {
                ShopifyOutOfStockPolicyResolutionRecorder.recordOutOfStockPolicyResolution(Path.CREATE, outOfStockPolicyResolution)
            }
            ProductCreationResult.Success(
                shopifyProductId = shopifyProductId,
                createdProduct = createInternalProductResponse.product!!,
                conversionResult = conversionResult,
            )
        } catch (e: Exception) {
            val errorMessage = "Failed to push product to Faire [DbPosProduct.id = $shopifyProductId]"
            if (e !is ApiFailureException) {
                logger.error(e, errorMessage)
            }
            val apiFailure = if (e is ApiFailureException) {
                e.failure
            } else {
                ApiFailure(
                    message = "${e.javaClass.name} thrown with message: ${e.message ?: "NULL"}.",
                    reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                )
            }
            ProductCreationResult.Failure(
                FaireProductPushResult.Failure.UnableToPushProduct(
                    apiFailure = apiFailure,
                    shopifyProductId = shopifyProductId,
                    variantsCount = conversionResult.product.options.size,
                ),
            )
        }
    }

    private fun persistProductMatchAfterReplication(
        importId: Id<DbBrandCatalogImport>,
        result: ProductCreationResult.Success,
    ): FaireProductPushResult {
        val createdProductToken = result.createdProduct.token!!.toToken<PRODUCT>()
        val requestedIdempotenceTokens = result.conversionResult.faireIdempotenceTokenToShopifyIdMap.keys

        val productForMatching = try {
            hydrateProductForMatching(
                createdInternalProduct = result.createdProduct,
                requestedIdempotenceTokens = requestedIdempotenceTokens,
                productToken = createdProductToken,
            )
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to hydrate Faire product for match persistence",
                CustomLogDetails.metadata(
                    "posProductId" to result.shopifyProductId,
                    "faireProductToken" to createdProductToken,
                ),
            )
            return matchPersistFailed(
                result = result,
                faireProductToken = createdProductToken,
                apiFailureMessage = "${e.javaClass.name} thrown with message: ${e.message ?: "NULL"}.",
            )
        }

        val persistResult = attemptPersistProductMatch(
            importId = importId,
            result = result,
            productForMatching = productForMatching,
            createdProductToken = createdProductToken,
        )

        if (persistResult is ProductMatchPairsResult.MissingReplicaOptions) {
            forceProductOptionReplication(persistResult.optionTokens)
            val retryResult = attemptPersistProductMatch(
                importId = importId,
                result = result,
                productForMatching = productForMatching,
                createdProductToken = createdProductToken,
            )
            return toFaireProductPushResult(
                matchResult = retryResult,
                result = result,
                createdProductToken = createdProductToken,
            )
        }

        return toFaireProductPushResult(
            matchResult = persistResult,
            result = result,
            createdProductToken = createdProductToken,
        )
    }

    /**
     * Replication failures are reported per product by the match persistence path, so a failure here must not abort
     * the rest of the import.
     */
    private fun forceProductOptionReplication(optionTokens: Set<Token<PRODUCT_OPTION>>) {
        if (optionTokens.isEmpty()) {
            return
        }

        try {
            ensureProductReplicationService.checkAndForceProductOptionReplication(optionTokens)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to force replication of Faire product options for catalog import match persistence",
                CustomLogDetails.metadata(
                    "faireProductOptionTokens" to optionTokens.take(MAX_PRODUCT_IDS_TO_LOG),
                ),
            )
        }
    }

    private fun hydrateProductForMatching(
        createdInternalProduct: InternalProduct,
        requestedIdempotenceTokens: Set<String>,
        productToken: Token<PRODUCT>,
    ): InternalProduct {
        val createdOptionIdempotenceTokens = liveFaireOptions(createdInternalProduct).mapNotNullToSet { it.idempotenceToken }
        if (requestedIdempotenceTokens.all { it in createdOptionIdempotenceTokens }) {
            return createdInternalProduct
        }

        return catalogsServiceClient.getProductsForBrandWithCursor(
            brandToken = brandLinkScoping.faireBrandToken.id,
            productTokens = setOf(productToken.id),
            limit = GET_FAIRE_PRODUCTS_MINIMUM_LIMIT,
            includeDeleted = true,
        ).products.single()
    }

    private fun attemptPersistProductMatch(
        importId: Id<DbBrandCatalogImport>,
        result: ProductCreationResult.Success,
        productForMatching: InternalProduct,
        createdProductToken: Token<PRODUCT>,
    ): ProductMatchPairsResult {
        return try {
            transactor.callPrimary { session ->
                val dbFaireBrandProduct = FaireBrandProductQueries.findByTokenOrNull(session, createdProductToken)
                    ?: return@callPrimary ProductMatchPairsResult.ProductNotReplicated

                when (
                    val buildResult = buildProductMatchPairs(
                        session = session,
                        dbFaireBrandProduct = dbFaireBrandProduct,
                        shopifyProductId = result.shopifyProductId,
                        createdInternalProduct = productForMatching,
                        faireIdempotenceTokenToExternalIdMap = result.conversionResult.faireIdempotenceTokenToShopifyIdMap,
                    )
                ) {
                    is ProductMatchPairsResult.Ready -> {
                        val dbBrandCatalogImport = session.load(importId)
                        persistProductMatchPairs(
                            session = session,
                            dbBrandCatalogImport = dbBrandCatalogImport,
                            shopifyProductId = result.shopifyProductId,
                            dbOptionPairs = buildResult.pairs,
                            preorderPosProductOptionIds = result.conversionResult.preorderPosProductOptionIds,
                            appliedPreorderPosProductOptionIds =
                            result.conversionResult.appliedPreorderPosProductOptionIds,
                        )
                        dbBrandCatalogImport.imported_products_count++
                        dbBrandCatalogImport.imported_product_variants_count += buildResult.pairs.size
                        session.update(dbBrandCatalogImport)
                        buildResult
                    }
                    else -> buildResult
                }
            }
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to persist product match",
                CustomLogDetails.metadata(
                    "posProductId" to result.shopifyProductId,
                    "faireProductToken" to createdProductToken,
                ),
            )
            ProductMatchPairsResult.ExceptionFailure(
                apiFailureMessage = "${e.javaClass.name} thrown with message: ${e.message ?: "NULL"}.",
            )
        }
    }

    private fun toFaireProductPushResult(
        matchResult: ProductMatchPairsResult,
        result: ProductCreationResult.Success,
        createdProductToken: Token<PRODUCT>,
    ): FaireProductPushResult {
        return when (matchResult) {
            is ProductMatchPairsResult.Ready -> FaireProductPushResult.Success
            is ProductMatchPairsResult.NoPairs -> {
                logger.warn(
                    message = "Failed to persist product match because every POS product option was removed during the import",
                    metadata = CustomLogDetails.metadata(
                        "faireProductToken" to createdProductToken,
                        "posProductId" to result.shopifyProductId,
                    ),
                )
                matchPersistFailed(
                    result = result,
                    faireProductToken = createdProductToken,
                    apiFailureMessage = "Every POS product option was removed before its Faire product match could be persisted.",
                )
            }
            is ProductMatchPairsResult.MissingCreatedOption -> {
                logger.warn(
                    message = "Failed to persist product match because catalogs returned existing product without the requested option",
                    metadata = CustomLogDetails.metadata(
                        "idempotenceToken" to matchResult.idempotenceToken,
                        "faireProductToken" to createdProductToken,
                        "posProductId" to result.shopifyProductId,
                    ),
                )
                matchPersistFailed(
                    result = result,
                    faireProductToken = createdProductToken,
                    apiFailureMessage = "Catalogs returned existing product without the requested option.",
                )
            }
            is ProductMatchPairsResult.MissingReplicaOptions -> {
                logger.warn(
                    message = "Failed to persist product match because Faire product options were not replicated to shop-integration",
                    metadata = CustomLogDetails.metadata(
                        "faireProductOptionTokens" to matchResult.optionTokens.take(MAX_PRODUCT_IDS_TO_LOG),
                        "faireProductToken" to createdProductToken,
                        "posProductId" to result.shopifyProductId,
                    ),
                )
                matchPersistFailed(
                    result = result,
                    faireProductToken = createdProductToken,
                    apiFailureMessage = "Faire product options ${
                        matchResult.optionTokens.joinToString()
                    } were not replicated to shop-integration after force replication.",
                )
            }
            is ProductMatchPairsResult.ProductNotReplicated -> {
                logger.warn(
                    message = "Faire brand product not replicated locally; skipping match persistence",
                    metadata = CustomLogDetails.metadata(
                        "faireProductToken" to createdProductToken,
                        "posProductId" to result.shopifyProductId,
                    ),
                )
                matchPersistFailed(
                    result = result,
                    faireProductToken = createdProductToken,
                    apiFailureMessage = "Faire brand product $createdProductToken was not replicated to shop-integration.",
                )
            }
            is ProductMatchPairsResult.ExceptionFailure -> matchPersistFailed(
                result = result,
                faireProductToken = createdProductToken,
                apiFailureMessage = matchResult.apiFailureMessage,
            )
        }
    }

    private fun matchPersistFailed(
        result: ProductCreationResult.Success,
        faireProductToken: Token<PRODUCT>,
        apiFailureMessage: String,
    ): FaireProductPushResult.MatchPersistFailed {
        return FaireProductPushResult.MatchPersistFailed(
            shopifyProductId = result.shopifyProductId,
            faireProductToken = faireProductToken,
            variantsCount = result.conversionResult.product.options.size,
            apiFailure = ApiFailure(
                message = apiFailureMessage,
                reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
            ),
        )
    }

    private fun liveFaireOptions(product: InternalProduct): List<InternalProductOption> {
        return product.options.filter { it.lifecycleState != SOFT_DELETED }
    }

    private fun buildProductMatchPairs(
        session: WriteSession,
        dbFaireBrandProduct: DbFaireBrandProduct,
        shopifyProductId: Id<DbPosProduct>,
        createdInternalProduct: InternalProduct,
        faireIdempotenceTokenToExternalIdMap: Map<String, String>,
    ): ProductMatchPairsResult {
        val dbShopifyProduct = session.load(shopifyProductId)
        val createdFaireOptionsByIdempotenceToken = liveFaireOptions(createdInternalProduct)
            .associateBy { it.idempotenceToken }
        val dbFaireOptionsByToken = dbFaireBrandProduct.options.associateBy { it.token.id }
        val dbPosProductOptionMap = dbShopifyProduct.options.associateBy { it.external_id }
        val dbOptionPairs = mutableListOf<Pair<DbFaireBrandProductOption, DbPosProductOption>>()
        val missingReplicaOptionTokens = mutableSetOf<Token<PRODUCT_OPTION>>()
        val removedPosProductOptions = mutableListOf<Pair<String, String>>()

        for ((idempotenceToken, posExternalId) in faireIdempotenceTokenToExternalIdMap) {
            val createdFaireOption = createdFaireOptionsByIdempotenceToken[idempotenceToken]
                ?: return ProductMatchPairsResult.MissingCreatedOption(idempotenceToken = idempotenceToken)

            val dbFaireProductOption = dbFaireOptionsByToken[createdFaireOption.token]
            if (dbFaireProductOption == null) {
                missingReplicaOptionTokens += createdFaireOption.token!!.toToken<PRODUCT_OPTION>()
                continue
            }

            val dbPosProductOption = dbPosProductOptionMap[posExternalId]
            if (dbPosProductOption == null) {
                removedPosProductOptions += Pair(idempotenceToken, posExternalId)
                continue
            }

            dbOptionPairs.add(Pair(dbFaireProductOption, dbPosProductOption))
        }

        if (missingReplicaOptionTokens.isNotEmpty()) {
            return ProductMatchPairsResult.MissingReplicaOptions(optionTokens = missingReplicaOptionTokens)
        }

        for ((idempotenceToken, posExternalId) in removedPosProductOptions) {
            logger.warn(
                message = "POS product option removed during catalog import; skipping option match",
                metadata = CustomLogDetails.metadata(
                    "posExternalId" to posExternalId,
                    "idempotenceToken" to idempotenceToken,
                    "posProductId" to shopifyProductId,
                    "faireProductToken" to dbFaireBrandProduct.token,
                ),
            )
            metricsClient.incrementCounter(CATALOG_IMPORT_POS_PRODUCT_OPTION_REMOVED_DURING_IMPORT_METRICS)
        }

        return if (dbOptionPairs.isEmpty()) {
            ProductMatchPairsResult.NoPairs
        } else {
            ProductMatchPairsResult.Ready(pairs = dbOptionPairs)
        }
    }

    private fun persistProductMatchPairs(
        session: WriteSession,
        dbBrandCatalogImport: DbBrandCatalogImport,
        shopifyProductId: Id<DbPosProduct>,
        dbOptionPairs: List<Pair<DbFaireBrandProductOption, DbPosProductOption>>,
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>?,
        appliedPreorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
    ) {
        val dbBrandLink = dbBrandCatalogImport.brand_link
        val dbShopifyProduct = session.load(shopifyProductId)

        brandProductOptionMatcher.createOrUpdateMatches(
            session = session,
            dbBrandLink = dbBrandLink,
            dbOptionPairs = dbOptionPairs,
            matchSourceData = DbBrandProductOptionMatch.Factory.MatchSourceData.CatalogImport(
                session,
                dbBrandCatalogImport,
            ),
        )
        if (preorderPosProductOptionIds != null) {
            preorderClassifiedProductOptionPersistor.persistMatchedOptions(
                session = session,
                dbBrandLink = dbBrandLink,
                dbOptionPairs = dbOptionPairs,
                preorderPosProductOptionIds = preorderPosProductOptionIds,
                reviewOnlyPosProductOptionIds = setOf(),
                appliedPosProductOptionIds = appliedPreorderPosProductOptionIds,
            )
        }

        val job = PushFaireBrandInventoryForPosOptionsJob(
            identifierToken = dbBrandLink.token,
            posProductOptionIds = dbShopifyProduct.options.map { it.id },
            triggeredBy = PRODUCT_MATCH,
        )
        jobPublisher.publish(job)
    }

    private fun markStarted(importId: Id<DbBrandCatalogImport>) {
        transactor.callPrimary { session ->
            val dbImport = session.load(importId)
            dbImport.markStarted()
            session.save(dbImport)
        }
    }

    private fun markFailed(importId: Id<DbBrandCatalogImport>, pushFailures: Iterable<FaireProductPushResult.Failure>) {
        outcomeRecorder.markFailed(
            importId = importId,
            apiFailure = BrandCatalogImportFailureAggregator.aggregate(pushFailures.map { it.apiFailure }),
            failurePoint = FAIRE_PUSH,
        )
    }

    private fun markPullingFromShopify(importId: Id<DbBrandCatalogImport>) {
        transactor.callPrimary { session ->
            val dbImport = session.load(importId)
            dbImport.markPullingFromShopify()
            session.save(dbImport)
        }
    }

    private fun markPulledFromShopify(importId: Id<DbBrandCatalogImport>) {
        transactor.callPrimary { session ->
            val dbImport = session.load(importId)
            dbImport.markPulledFromShopify()
            session.save(dbImport)
        }
    }

    private fun markPushingToFaire(importId: Id<DbBrandCatalogImport>) {
        transactor.callPrimary { session ->
            val dbImport = session.load(importId)
            dbImport.markPushingToFaire()
            session.save(dbImport)
        }
    }

    private fun resetFailedProductCounts(importId: Id<DbBrandCatalogImport>) {
        transactor.callPrimary { session ->
            val dbImport = session.load(importId)
            dbImport.failedProductsCount = 0
            dbImport.failedProductVariantsCount = 0
            session.save(dbImport)
        }
    }

    private fun markSucceededIfNotCancelled(importId: Id<DbBrandCatalogImport>) {
        val (defaultUserToken, brandCatalogImportSuccessfulData) = transactor.callPrimary { session ->
            if (isCancelled(importId)) {
                return@callPrimary null
            }

            val dbImport = session.load(importId)
            dbImport.markSucceeded()
            session.save(dbImport)

            val userToken = BrandLinkDefaultUserTokenQueries.findDefaultUserToken(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
            )?.userToken ?: brandLinkDefaultUserInfoFactory.create(
                session = session,
                dbBrandLinkId = brandLinkScoping.brandLinkId,
                defaultUserToken = dbImport.user_token,
            ).userToken

            Pair(
                userToken,
                SuccessfulCatalogImportEmailData(
                    productTag = dbImport.product_tags.firstOrNull(),
                    importedProductsCount = dbImport.imported_products_count,
                    importedAsDraft = dbImport.productCreationLifecycleState == DRAFT,
                ),
            )
        } ?: return

        // Null assertion should be fine since imports should always have imported products count
        if (brandCatalogImportSuccessfulData.importedProductsCount <= 0) return

        sendSuccessfulCatalogImportEmail(
            userToken = defaultUserToken,
            emailData = brandCatalogImportSuccessfulData,
            importId = importId,
        )
    }

    private fun sendSuccessfulCatalogImportEmail(
        userToken: Token<USER>,
        emailData: SuccessfulCatalogImportEmailData,
        importId: Id<DbBrandCatalogImport>,
    ) {
        if (brandLinkScoping.posSource == SHOPIFY_SALES_CHANNEL_BRAND) {
            val requestData = BrandCatalogImportSuccessfulV2(
                brandToken = brandLinkScoping.faireBrandToken.id,
                importedAsDraft = emailData.importedAsDraft,
                importedProductsCount = emailData.importedProductsCount,
            )
            outgoingEmailSender.sendNow(
                template = EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2,
                toUser = userToken,
                data = requestData,
                idempotenceToken = "$importId:${EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2}",
                intendedRecipients = setOf(
                    EmailRecipientData(userToken = userToken, type = EmailRecipientData.Type.TO),
                ),
            )
        }
    }

    private fun isCancelled(importId: Id<DbBrandCatalogImport>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            session.load(importId).state == CANCELLED
        }
    }

    data class ProductsToImportData(
        val totalProductsCount: Int,
        val validPosProductIds: Collection<Id<DbPosProduct>>,

        // non-null for PRODUCT_VARIANT_IDS import type
        val selectedPosProductOptionIds: Map<Id<DbPosProduct>, List<Id<DbPosProductOption>>>?,
    )

    data class SuccessfulCatalogImportEmailData(
        val productTag: String?,
        val importedAsDraft: Boolean,
        val importedProductsCount: Long,
    )

    private sealed interface ProductCreationResult {
        data class Success(
            val shopifyProductId: Id<DbPosProduct>,
            val createdProduct: InternalProduct,
            val conversionResult: ShopifyToFaireProductConverter.ConversionResult.Success,
        ) : ProductCreationResult

        data object Skip : ProductCreationResult

        data class Failure(val pushResult: FaireProductPushResult.Failure) : ProductCreationResult
    }

    private sealed interface FaireProductPushResult {
        data object Success : FaireProductPushResult
        data object Skip : FaireProductPushResult

        /**
         * The product was pushed to Faire successfully, but persisting the match locally in
         * shop-integration failed. The catalog import is still considered successful from
         * Faire's perspective.
         */
        data class MatchPersistFailed(
            val shopifyProductId: Id<DbPosProduct>,
            val faireProductToken: Token<PRODUCT>,
            val variantsCount: Int,
            val apiFailure: ApiFailure,
        ) : FaireProductPushResult

        sealed interface Failure : FaireProductPushResult {
            val apiFailure: ApiFailure
            val shopifyProductId: Id<DbPosProduct>
            val variantsCount: Int

            class UnableToConvertProduct(
                message: String,
                override val shopifyProductId: Id<DbPosProduct>,
                override val variantsCount: Int,
            ) : Failure {
                override val apiFailure: ApiFailure = ApiFailure(
                    reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                    message = "Failed to convert Shopify product to Faire product: $message",
                )
            }

            class UnableToPushProduct(
                override val apiFailure: ApiFailure,
                override val shopifyProductId: Id<DbPosProduct>,
                override val variantsCount: Int,
            ) : Failure
        }
    }

    private sealed interface ProductMatchPairsResult {
        data class MissingCreatedOption(val idempotenceToken: String) : ProductMatchPairsResult

        data class MissingReplicaOptions(val optionTokens: Set<Token<PRODUCT_OPTION>>) : ProductMatchPairsResult

        data object NoPairs : ProductMatchPairsResult

        data class Ready(val pairs: List<Pair<DbFaireBrandProductOption, DbPosProductOption>>) : ProductMatchPairsResult

        data object ProductNotReplicated : ProductMatchPairsResult

        data class ExceptionFailure(val apiFailureMessage: String) : ProductMatchPairsResult
    }

    companion object {
        const val PRODUCT_PROCESSING_BATCH_SIZE = 25

        private const val CATALOG_IMPORT_PREFIX = "brand_shopify_catalog_import"
        const val CATALOG_IMPORT_PRODUCT_FIRST_IMAGE_MISSING_METRICS = "$CATALOG_IMPORT_PREFIX.product_missing_images.first"
        const val CATALOG_IMPORT_PRODUCT_TOTAL_IMAGE_MISSING_METRICS = "$CATALOG_IMPORT_PREFIX.product_missing_images.total"
        const val CATALOG_IMPORT_PRODUCT_ANY_IMAGE_MISSING_METRICS = "$CATALOG_IMPORT_PREFIX.product_missing_images.any"
        const val CATALOG_IMPORT_PRODUCT_ALL_IMAGES_MISSING_METRICS = "$CATALOG_IMPORT_PREFIX.product_missing_images.all"
        private const val CATALOG_IMPORT_POS_PRODUCT_OPTION_REMOVED_DURING_IMPORT_METRICS =
            "$CATALOG_IMPORT_PREFIX.pos_product_option_removed_during_import"
        private const val DUPLICATE_VARIATION_VALUES_SLOW_LOG_KEY = "$CATALOG_IMPORT_PREFIX.duplicate_variation_values"
        val SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE = setOf(Status.archived.name, Status.draft.name)
    }
}

package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler.AbortJobException
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.settings.ShopifyProductImportSetting.ENABLE_FAIRE_PRODUCT_RECREATION_PAST_DELETED_PRODUCT_261202
import com.faire.settings.ShopifyProductImportSetting.ENABLE_FAIRE_PRODUCT_RECREATION_PAST_ORPHANED_DRAFT_PRODUCT_261209
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SYNC
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Path
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionRecorder
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter.ConversionResult
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.faire.brand.entity_resolution.BrandEntityResolutionPendingLinkQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.replication.EnsureProductReplicationToShopIntegrationService
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerConfig
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.PreorderClassifiedProductOptionPersistor
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.syncjobs.configs.SyncConfigService
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

private val BUFFER_DELAY = Duration.ofMinutes(5)

@OperationalDoc(
    purpose = """
        <Fill: WHAT and WHY, and where this fits in the relevant user journey>
    """,
    failureImpact = """
        <Fill: User impact of failure. Will this get automatically retried, do users see errors,
        is there financial or downstream data impact?
        If a new engineer was responding to a ticket or page for this job failing, what would be
        important for them to know?>
    """,
)
/**
 * Job handler to create a product on Faire for a given POS product.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CreateFaireBrandProductJobHandler @Inject internal constructor(
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val jobPublisher: JobPublisher,
    private val productAutoCreationPreconditionValidator: ProductAutoCreationPreconditionValidator,
    private val shopifyToFaireProductConverter: ShopifyToFaireProductConverter,
    private val transactor: Transactor,
    private val faireProductImagePusher: FaireProductImagePusher,
    private val faireProductCreationHelper: FaireProductCreationHelper,
    private val faireProductSoftDeletionDetector: FaireProductSoftDeletionDetector,
    private val syncConfigService: SyncConfigService,
    private val ensureProductReplicationService: EnsureProductReplicationToShopIntegrationService,
    private val settings: Settings,
    private val preorderClassifiedProductOptionPersistor: PreorderClassifiedProductOptionPersistor,
    private val shopifyDbPosProductValidator: ShopifyDbPosProductValidator,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, CreateFaireBrandProductJob>() {

    override fun handleInTokenScope(job: CreateFaireBrandProductJob): JobRun {
        return when (val validationResult = validateStateForProductCreation(job)) {
            is StateValidationResult.Valid -> {
                createProduct(job)
                JobRun.done("Created product on Faire for pos product ${job.posProductId}")
            }
            is StateValidationResult.Invalid -> {
                JobRun.skip("Invalid state for product creation: ${validationResult.message}")
            }
            is StateValidationResult.NotReady -> {
                JobRun.tryLater(
                    message = "Not ready for product creation: ${validationResult.message}",
                    duration = getJobExecutionDelay(),
                )
            }
        }
    }

    private fun createProduct(job: CreateFaireBrandProductJob) {
        val brandToken = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByToken(session, job.brandLinkToken).faire_brand.token
        }
        val importableOptionIds = if (isEntityResolutionMatchingEnabled(brandToken)) {
            transactor.callPrimaryReadOnly { session ->
                findImportablePosProductOptions(
                    session = session,
                    dbBrandLink = BrandLinkQueries.findByToken(session, job.brandLinkToken),
                    dbPosProduct = session.load(job.posProductId),
                ).map { it.id }
            }
        } else {
            null
        }
        val (dataForProductCreation, product) = createProductSkippingDeletedFaireProducts(
            job = job,
            brandToken = brandToken,
            importableOptionIds = importableOptionIds,
        )
        val outOfStockPolicyResolution = dataForProductCreation.conversionResult.outOfStockPolicyResolution
        if (outOfStockPolicyResolution != null) {
            ShopifyOutOfStockPolicyResolutionRecorder.recordOutOfStockPolicyResolution(Path.CREATE, outOfStockPolicyResolution)
        }
        ensureProductContainsAllRequestedOptions(job, product, dataForProductCreation)

        matchProduct(job.posProductId, job.brandLinkToken, dataForProductCreation, product)
    }

    private fun createProductSkippingDeletedFaireProducts(
        job: CreateFaireBrandProductJob,
        brandToken: Token<BRAND>,
        importableOptionIds: List<Id<DbPosProductOption>>?,
    ): CreatedFaireProduct {
        return FaireProductIdempotenceTokenResolver.createSkippingDeletedFaireProducts(
            posProductId = job.posProductId,
            isSkippingDeletedFaireProductsEnabled =
            settings.get(brandToken, ENABLE_FAIRE_PRODUCT_RECREATION_PAST_DELETED_PRODUCT_261202),
            createWithDeletedFaireProductsSkipped = { deletedFaireProductsSkipped ->
                createProductForIdempotencePrefix(job, brandToken, importableOptionIds, deletedFaireProductsSkipped)
            },
            deletedFaireProductToken = { created ->
                created.product.takeIf { it.lifecycleState == Product.LifecycleState.SOFT_DELETED }?.token
            },
        )
    }

    private fun createProductForIdempotencePrefix(
        job: CreateFaireBrandProductJob,
        brandToken: Token<BRAND>,
        importableOptionIds: List<Id<DbPosProductOption>>?,
        deletedFaireProductsSkipped: Int,
    ): CreatedFaireProduct {
        val idempotenceTokenPrefix = transactor.callPrimaryReadOnly { session ->
            FaireProductIdempotenceTokenResolver.getIdempotenceTokenPrefix(
                session = session,
                posProductId = job.posProductId,
                deletedFaireProductsSkipped = deletedFaireProductsSkipped,
                isSkippingOrphanedDraftFaireProductsEnabled =
                settings.get(brandToken, ENABLE_FAIRE_PRODUCT_RECREATION_PAST_ORPHANED_DRAFT_PRODUCT_261209),
            )
        }
        val imagePushResult = if (importableOptionIds == null) {
            pushImagesToFaire(job.posProductId, idempotenceTokenPrefix)
        } else {
            faireProductImagePusher.pushShopifyProductImagesToFaire(
                shopifyProductId = job.posProductId,
                shopifyProductOptionIds = importableOptionIds,
                idempotenceTokenPrefix = idempotenceTokenPrefix,
            )
        }
        val dataForProductCreation = getDataForProductCreation(
            job.posProductId,
            job.brandLinkToken,
            importableOptionIds,
            imagePushResult,
            idempotenceTokenPrefix,
        )

        val duplicatedVariationEntry =
            DuplicateVariationValuesDetector.findDuplicatedVariationEntry(dataForProductCreation.conversionResult.product.variationMap)
        if (duplicatedVariationEntry != null) {
            logger.warn(
                "Duplicate Variation values found",
                mapOf(
                    "posProductId" to job.posProductId,
                    "variationName" to (duplicatedVariationEntry.name ?: ""),
                    "values" to duplicatedVariationEntry.entryValues.joinToString(", "),
                ),
            )
            throw SkipJobException("Skipping product creation for [id = ${job.posProductId}] due to duplicate variation values")
        }

        return CreatedFaireProduct(
            dataForProductCreation = dataForProductCreation,
            product = createProductOnFaire(job.posProductId, dataForProductCreation),
        )
    }

    private fun validateStateForProductCreation(job: CreateFaireBrandProductJob): StateValidationResult {
        val posProductId = job.posProductId

        val changeSet = job.changeSet
        if (changeSet != null) {
            validateChangeSetState(changeSet)
        }

        val productReadiness = when (val firstCheck = checkProductReadiness(job)) {
            ProductReadiness.MISSING_VALIDATION_RESULT -> {
                computeValidationResult(posProductId)
                checkProductReadiness(job)
            }
            else -> firstCheck
        }

        when (productReadiness) {
            ProductReadiness.MISSING_VALIDATION_RESULT -> return StateValidationResult.NotReady(
                "Product has no validation result yet, delaying product creation",
            )
            ProductReadiness.IMAGES_NOT_READY -> return StateValidationResult.NotReady(
                "Product has images that are not ready yet, delaying product creation",
            )
            ProductReadiness.READY -> Unit
        }

        runAutomaticSkuMatcherForProduct(job)

        val productCreationState = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val dbBrandLink = BrandLinkQueries.findByToken(session, job.brandLinkToken)

            ProductCreationState(
                matchedFaireProductTokens = productAutoCreationPreconditionValidator.findMatchedFaireProductTokens(
                    session = session,
                    posProductId = posProductId,
                ),
                brandToken = dbBrandLink.faire_brand.token,
                hasOnlyPendingOptions = hasOnlyPendingOptions(session, dbBrandLink, dbPosProduct),
            )
        }

        return when {
            productCreationState.matchedFaireProductTokens.isNotEmpty() -> {
                if (
                    faireProductSoftDeletionDetector.anySoftDeleted(
                        productCreationState.brandToken,
                        productCreationState.matchedFaireProductTokens,
                    )
                ) {
                    StateValidationResult.NotReady("Product has been deleted on Faire, waiting for deletion to be replicated")
                } else {
                    StateValidationResult.Invalid("Product already created on Faire")
                }
            }
            productCreationState.hasOnlyPendingOptions -> {
                StateValidationResult.Invalid("Every Shopify variant of the product has a pending entity resolution link")
            }
            else -> StateValidationResult.Valid()
        }
    }

    private fun checkProductReadiness(job: CreateFaireBrandProductJob): ProductReadiness {
        val posProductId = job.posProductId
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val dbBrandLink = productAutoCreationPreconditionValidator.validateBrandLink(session, job.brandLinkToken)

            if (productAutoCreationPreconditionValidator.isPosProductDeleted(session, posProductId)) {
                throw SkipJobException("Product is not published on Shopify")
            }

            if (!productAutoCreationPreconditionValidator.isImportToFaireConfigured(session, dbBrandLink.id)) {
                throw SkipJobException("Brand link is not configured to import products to Faire")
            }

            val dbPosValidationResult = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)
                ?: return@callPrimaryReadOnly ProductReadiness.MISSING_VALIDATION_RESULT
            if (
                dbPosValidationResult.productHasMoreThanThreeVariants
                || dbPosValidationResult.productHasMoreThanMaxSupportedOptions
            ) {
                throw SkipJobException("Product has too many options or variants to be created on Faire")
            }

            // Check if images are ready after all the basic validations
            val importableOptions = findImportablePosProductOptions(session, dbBrandLink, dbPosProduct)
            if (hasNotReadyImages(session, dbPosProduct, importableOptions)) {
                ProductReadiness.IMAGES_NOT_READY
            } else {
                ProductReadiness.READY
            }
        }
    }

    private fun computeValidationResult(posProductId: Id<DbPosProduct>) {
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            session.load(posProductId).pos_link.token
        }
        shopifyDbPosProductValidator.validateAndPostProductResourceFeedback(posLinkToken, posProductId)
    }

    private fun runAutomaticSkuMatcherForProduct(job: CreateFaireBrandProductJob) {
        val skuMatchingScope = transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, job.brandLinkToken)
            if (!dbBrandLink.automaticProductMatching) {
                return@callPrimaryReadOnly null
            }
            val productSkus = session.load(job.posProductId).options
                .asSequence()
                .filterNot { it.deleted }
                .mapNotNullToSet { it.sku?.takeIf { sku -> sku.isNotEmpty() } }
            if (productSkus.isEmpty()) null else SkuMatchingScope(dbBrandLink.id, productSkus)
        } ?: return

        brandProductOptionMatcher.runAutomaticSkuMatcher(
            brandLinkId = skuMatchingScope.brandLinkId,
            skusToMatch = skuMatchingScope.skus,
        )
    }

    private fun validateChangeSetState(changeSet: ChangeSet) {
        // Changes to fields like name and description are not relevant for the product creation job.
        // The ones below are important because we validate them before creating the product.
        val productWasActivated = changeSet[DbPosProduct::status]?.newValue == ShopifyProduct.Status.active.name
        val productWasUndeleted = changeSet[DbPosProduct::deleted]?.newValue == false

        if (!productWasActivated && !productWasUndeleted) {
            throw SkipJobException("Product was not activated or undeleted")
        }
    }

    /**
     * Checks if the product or any of its options have images that are not ready yet.
     * Returns true if any images are in NOT_READY status (PROCESSING or UPLOADED on Shopify).
     */
    private fun hasNotReadyImages(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        importableOptions: List<DbPosProductOption>,
    ): Boolean {
        // Check product-level images
        if (dbPosProduct.imagesV2.any { it.status == DbPosImageV2.Status.NOT_READY }) {
            return true
        }

        // Check option-level images for options that will be created
        return importableOptions
            .asSequence()
            .flatMap { it.imagesV2 }
            .any { it.status == DbPosImageV2.Status.NOT_READY }
    }

    /**
     * The job execution delay is set to the job run interval plus a buffer to ensure that the product deletion is
     * replicated to the sync service before attempting to recreate the product.
     */
    private fun getJobExecutionDelay(): Duration {
        val faireProductPullerSyncConfig = syncConfigService.getReadOnlySyncConfig(FaireBrandProductPullerConfig)
        return Duration.ofSeconds(faireProductPullerSyncConfig.jobRunIntervalSeconds) + BUFFER_DELAY
    }

    private fun pushImagesToFaire(
        posProductId: Id<DbPosProduct>,
        idempotenceTokenPrefix: String,
    ): ImagePushResult {
        val allOptionIds = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct
                .options
                .asSequence()
                .filterNot { it.deleted }
                .map { it.id }
                .toList()
        }

        return faireProductImagePusher.pushShopifyProductImagesToFaire(
            shopifyProductId = posProductId,
            shopifyProductOptionIds = allOptionIds,
            idempotenceTokenPrefix = idempotenceTokenPrefix,
        )
    }

    private fun createProductOnFaire(
        posProductId: Id<DbPosProduct>,
        dataForProductCreation: DataForProductCreation,
    ): InternalProduct {
        return try {
            faireProductCreationHelper.pushProductToFaireAndMaybeFallbackToDraft(
                posProductId = posProductId,
                product = dataForProductCreation.conversionResult.product,
                brandToken = dataForProductCreation.brandToken,
                posProductUpdatedAt = dataForProductCreation.conversionResult.posProductUpdatedAt,
            ).product!!
        } catch (e: ApiFailureException) {
            if (e.failure.reason != ApiFailureReason.BAD_REQUEST) {
                throw e
            }
            logger.warn(
                "Catalogs rejected product creation",
                mapOf(
                    "posProductId" to posProductId,
                    "brandToken" to dataForProductCreation.brandToken,
                    "failureMessage" to (e.failure.message ?: ""),
                    "httpCode" to (e.failure.httpCode ?: ""),
                    "serviceErrorCode" to (e.failure.serviceErrorCode ?: ""),
                    "fieldName" to (e.failure.fieldName ?: ""),
                ),
            )
            throw SkipJobException(
                "Skipping product creation for [id = $posProductId]: Catalogs rejected the product: ${e.failure.message}",
            )
        }
    }

    private fun getDataForProductCreation(
        posProductId: Id<DbPosProduct>,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        importableOptionIds: List<Id<DbPosProductOption>>?,
        imagePushResult: ImagePushResult,
        idempotenceTokenPrefix: String,
    ): DataForProductCreation {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)

            val conversionResult = shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                session = session,
                dbPosProduct = dbPosProduct,
                dbPosProductOptionIds = importableOptionIds ?: dbPosProduct.options.map { it.id },
                productCreationLifecycleState = getProductCreationLifecycleState(session, posProductId, dbBrandLink),
                idempotencePrefix = idempotenceTokenPrefix,
                imagePushResult = imagePushResult,
                dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                caseSize = dbBrandLink.defaultCaseSize.toLong(),
                minOrderQuantity = dbBrandLink.defaultMinOrderQuantity.toLong(),
            )

            when (conversionResult) {
                is ConversionResult.Success -> {
                    DataForProductCreation(
                        conversionResult = conversionResult,
                        brandToken = dbBrandLink.faire_brand.token,
                    )
                }
                is ConversionResult.Skip -> {
                    throw SkipJobException("Shopify product cannot be converted to Faire product: ${conversionResult.message}")
                }
                is ConversionResult.Failure -> {
                    // TODO(FD-234087): issue a product resource feedback when this happens
                    throw AbortJobException("Shopify product cannot be converted to Faire product: ${conversionResult.message}")
                }
            }
        }
    }

    private fun hasOnlyPendingOptions(session: ReadSession, dbBrandLink: DbBrandLink, dbPosProduct: DbPosProduct): Boolean {
        return dbPosProduct.options.any { !it.deleted } &&
            findImportablePosProductOptions(session, dbBrandLink, dbPosProduct).isEmpty()
    }

    private fun findImportablePosProductOptions(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        dbPosProduct: DbPosProduct,
    ): List<DbPosProductOption> {
        val nonDeletedOptions = dbPosProduct.options.filterNot { it.deleted }
        if (!isEntityResolutionMatchingEnabled(dbBrandLink.faire_brand.token)) {
            return nonDeletedOptions
        }
        val pendingShopifyVariantIds = BrandEntityResolutionPendingLinkQueries.findPendingShopifyVariantIds(
            session = session,
            brandLinkId = dbBrandLink.id,
            shopifyVariantIds = nonDeletedOptions.mapNotNull { it.external_id.toLongOrNull() },
        )
        return nonDeletedOptions.filterNot { it.external_id.toLongOrNull() in pendingShopifyVariantIds }
    }

    private fun isEntityResolutionMatchingEnabled(brandToken: Token<BRAND>): Boolean {
        return settings.get(brandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106)
    }

    private fun getProductCreationLifecycleState(
        session: ReadSession,
        posProductId: Id<DbPosProduct>,
        dbBrandLink: DbBrandLink,
    ): ProductCreationLifecycleState {
        val importProductsToFaireAs = dbBrandLink.importProductsToFaireAs!!
        val hasMissingRequiredInfo = importProductsToFaireAs == ProductCreationLifecycleState.PUBLISHED &&
            ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)?.hasAnyMissingInfoErrors() == true
        return ProductCreationLifecycleStateResolver.resolve(importProductsToFaireAs, hasMissingRequiredInfo)
    }

    private fun getDbOptionPairs(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        dbFaireBrandProduct: DbFaireBrandProduct,
        internalProduct: InternalProduct,
        faireIdempotenceTokenToExternalIdMap: Map<String, String>,
    ): List<Pair<DbFaireBrandProductOption, DbPosProductOption>> {
        val faireOptionsMap = internalProduct.options.associateBy { it.token }
        val dbPosProductOptionMap = dbPosProduct.options
            .asSequence()
            .filterNot { it.deleted }
            .associateBy { it.external_id }
        return dbFaireBrandProduct.options.map { dbFaireProductOption ->
            val faireOption = faireOptionsMap.getValue(dbFaireProductOption.token.id)
            val posExternalId = faireIdempotenceTokenToExternalIdMap.getValue(faireOption.idempotenceToken!!)
            val dbPosProductOption = dbPosProductOptionMap.getValue(posExternalId)

            Pair(dbFaireProductOption, dbPosProductOption)
        }
    }

    private fun matchProduct(
        posProductId: Id<DbPosProduct>,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        dataForProductCreation: DataForProductCreation,
        product: InternalProduct,
    ) {
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionTokens = product.options.mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }
        ensureProductReplicationService.checkAndForceProductOptionReplication(optionTokens)

        transactor.callPrimary { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(session, productToken)

            val dbPosProduct = session.load(posProductId)
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
            val dbOptionPairs = getDbOptionPairs(
                session = session,
                dbPosProduct = dbPosProduct,
                dbFaireBrandProduct = dbFaireBrandProduct,
                internalProduct = product,
                faireIdempotenceTokenToExternalIdMap =
                dataForProductCreation.conversionResult.faireIdempotenceTokenToShopifyIdMap,
            )

            brandProductOptionMatcher.createOrUpdateMatches(
                session = session,
                dbBrandLink = dbBrandLink,
                dbOptionPairs = dbOptionPairs,
                matchSourceData = MatchSourceData.Simple(source = AUTOMATIC_BY_SYNC),
            )
            val preorderPosProductOptionIds = dataForProductCreation.conversionResult.preorderPosProductOptionIds
            if (preorderPosProductOptionIds != null) {
                preorderClassifiedProductOptionPersistor.persistMatchedOptions(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    dbOptionPairs = dbOptionPairs,
                    preorderPosProductOptionIds = preorderPosProductOptionIds,
                    reviewOnlyPosProductOptionIds = setOf(),
                    appliedPosProductOptionIds = dataForProductCreation.conversionResult.appliedPreorderPosProductOptionIds,
                )
            }

            jobPublisher.publish(
                PushFaireBrandInventoryForPosOptionsJob(
                    identifierToken = dbBrandLink.token,
                    posProductOptionIds = dbPosProduct.options.map { it.id },
                    triggeredBy = FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH,
                ),
            )
        }
    }

    /**
     * This scenario happens when a product is imported to Faire with some options, and then the pos product is updated on
     * with completely new option set. In this case, we need to ensure that the product on Faire contains all the options
     * that were requested to be created. Syncing option changes is not supported at the moment, so we skip the job in
     * this case.
     */
    private fun ensureProductContainsAllRequestedOptions(
        job: CreateFaireBrandProductJob,
        createdProduct: InternalProduct,
        dataForProductCreation: DataForProductCreation,
    ) {
        val internalProductOptionsIdempotenceTokens = createdProduct.options.mapToSet { it.idempotenceToken }
        val requestedOptionIdempotenceTokens = dataForProductCreation.conversionResult.faireIdempotenceTokenToShopifyIdMap
            .keys.toSet()

        if ((internalProductOptionsIdempotenceTokens - requestedOptionIdempotenceTokens).isEmpty()) {
            return
        }
        if (isMatchedToAnotherPosProduct(job, createdProduct.token!!.toToken())) {
            throw SkipJobException("Product already exists on Faire and is linked to another Shopify product")
        }
        throw SkipJobException("Product already exists on Faire with different options")
    }

    private fun isMatchedToAnotherPosProduct(job: CreateFaireBrandProductJob, faireProductToken: Token<PRODUCT>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.getMatchedPosProductIdsForFaireProductToken(
                session = session,
                brandLinkId = BrandLinkQueries.findByToken(session, job.brandLinkToken).id,
                faireProductToken = faireProductToken,
            ).any { it != job.posProductId }
        }
    }

    private enum class ProductReadiness {
        READY,
        MISSING_VALIDATION_RESULT,
        IMAGES_NOT_READY,
    }

    private data class SkuMatchingScope(
        val brandLinkId: Id<DbBrandLink>,
        val skus: Set<String>,
    )

    private data class ProductCreationState(
        val matchedFaireProductTokens: Collection<Token<PRODUCT>>,
        val brandToken: Token<BRAND>,
        val hasOnlyPendingOptions: Boolean,
    )

    private data class DataForProductCreation(
        val conversionResult: ConversionResult.Success,
        val brandToken: Token<BRAND>,
    )

    private data class CreatedFaireProduct(
        val dataForProductCreation: DataForProductCreation,
        val product: InternalProduct,
    )

    private sealed interface StateValidationResult {
        data class Invalid(val message: String) : StateValidationResult

        data class NotReady(val message: String) : StateValidationResult

        class Valid : StateValidationResult {
            override fun equals(other: Any?): Boolean {
                return other is Valid
            }
        }
    }
}

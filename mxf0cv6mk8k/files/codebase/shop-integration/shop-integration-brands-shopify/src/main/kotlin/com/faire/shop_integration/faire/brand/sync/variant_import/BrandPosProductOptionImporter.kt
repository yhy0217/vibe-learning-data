package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.applyIfNotNull
import com.faire.common.filterToSet
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_VARIANT_IMPORT_TESTER_INHERITANCE_260924
import com.faire.settings.ShopifyVariantImportBatchingSetting.ENABLE_SHOPIFY_VARIANT_IMPORT_BATCHING_261202
import com.faire.settings.ShopifyVariantImportBatchingSetting.SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.replication.EnsureProductReplicationToShopIntegrationService
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher
import com.faire.shop_integration.faire.brand.sync.content_sync.isImageContentSyncEnabled
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator.ValidationResult
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportPartialImportMetric
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportUpdateProductDurationMetric
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportUpdateProductOptionsMetric
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportUpdateProductOutcome
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.PreorderClassifiedProductOptionPersistor
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOptionFields
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOptionsToCreate
import com.faire.shop_integration.link.brand.preorder_sync.PushPreorderFieldsToFaireJob
import com.faire.shop_integration.link.brand.preorder_sync.ShopifyPreorderCreateFieldsService
import com.faire.shop_integration.shopify_sales_channel.TriggerPostShopifyProductResourceFeedbackJob
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val PRODUCT_SYNC_TYPE_VARIANT_IMPORT = "VARIANT_IMPORT"

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)

/**
 * Handles the import of POS product options to their matched Faire products.
 *
 * This class orchestrates the complete workflow for importing product variants from external POS systems
 * (like Shopify) into Faire's product catalog. It ensures that only eligible options are imported,
 * handles image synchronization, and maintains consistency between the POS and Faire product data.
 *
 * The import process includes:
 * - Validating the import request and current state
 * - Filtering eligible product options based on business rules
 * - Preparing and executing updates to create or update the product options
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImporter @Inject internal constructor(
    private val transactor: Transactor,
    private val validator: BrandProductOptionsImportValidator,
    private val eligibilityChecker: BrandPosProductOptionImportEligibilityChecker,
    private val shopifyToFaireProductConverter: ShopifyToFaireProductConverter,
    private val brandProductUpdatesPushService: BrandProductUpdatesPushService,
    private val ensureProductReplicationService: EnsureProductReplicationToShopIntegrationService,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val jobPublisher: JobPublisher,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val shopifyToFaireImageMatcherFactory: ShopifyToFaireImageMatcher.Factory,
    private val settings: Settings,
    private val shopifyPreorderCreateFieldsService: ShopifyPreorderCreateFieldsService,
    private val preorderClassifiedProductOptionPersistor: PreorderClassifiedProductOptionPersistor,
    private val clock: Clock,
    private val importLocker: BrandPosProductOptionImportLocker,
) {
    /**
     * Imports POS product options to their matched Faire product.
     *
     * This method orchestrates the complete import workflow:
     * 1. Validates that the brand link and POS product meet import requirements
     * 2. Loads and verifies that a Faire product match exists
     * 3. Filters options to identify those eligible for import or update
     * 4. Updates the Faire product with new options and variation mappings
     *
     * The import will only proceed if there are new options to create. Existing options
     * may have their variations updated to maintain consistency with the POS system.
     *
     * @param brandLinkToken The token identifying the brand's POS system connection
     * @param posProductId The ID of the POS product whose options should be imported
     * @return ImportResult.Imported if successful, ImportResult.NotImported with a reason if not
     */
    fun importPosProductOptions(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        targetFaireProductToken: Token<PRODUCT>? = null,
    ): ImportResult {
        val brandToken = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByTokenOrNull(session, brandLinkToken)?.faire_brand?.token
        }
        val isBatchingEnabled =
            brandToken != null && settings.get(brandToken, ENABLE_SHOPIFY_VARIANT_IMPORT_BATCHING_261202)
        if (!isBatchingEnabled) {
            return importOnce(brandLinkToken, posProductId, targetFaireProductToken, isBatchingEnabled, lockRefresher = null)
        }

        return importLocker.withLock(brandLinkToken, posProductId) { lockRefresher ->
            importOnce(brandLinkToken, posProductId, targetFaireProductToken, isBatchingEnabled, lockRefresher)
        }
    }

    private fun importOnce(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        targetFaireProductToken: Token<PRODUCT>?,
        isBatchingEnabled: Boolean,
        lockRefresher: RefreshableGlobalLock.LockRefresher?,
    ): ImportResult {
        val preparedImport = prepareImport(brandLinkToken, posProductId, targetFaireProductToken, isBatchingEnabled)
        return when (preparedImport) {
            is PreparedImport.Ready -> sendBatches(preparedImport, posProductId, lockRefresher)
            is PreparedImport.NotReady -> ImportResult.NotImported(preparedImport.reason)
            is PreparedImport.OnlyOrphanedOptionsMatched -> ImportResult.Imported
        }
    }

    private fun prepareImport(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        targetFaireProductToken: Token<PRODUCT>?,
        isBatchingEnabled: Boolean,
    ): PreparedImport {
        val matchedProductTokensResult = transactor.callPrimaryReadOnly { session ->
            loadMatchedProductTokens(session, brandLinkToken, posProductId, targetFaireProductToken)
        }

        if (matchedProductTokensResult is MatchedProductTokensResult.NotReady) {
            return PreparedImport.NotReady(matchedProductTokensResult.reason)
        }

        val matchedProductTokens = matchedProductTokensResult as MatchedProductTokensResult.Ready
        val internalFaireProduct = fetchFaireProduct(
            brandToken = matchedProductTokens.brandToken,
            faireProductToken = matchedProductTokens.faireProductToken,
        )

        var preparedData = prepareDataForImportInReadTransaction(
            brandLinkToken = brandLinkToken,
            posProductId = posProductId,
            internalFaireProduct = internalFaireProduct,
            matchOrphanedFaireOptions = true,
        )
        var matchedOrphanedOptions = false
        if (preparedData is PreparedData.OrphanedOptionsFound) {
            when (matchOrphanedOptions(matchedProductTokens, posProductId, preparedData)) {
                OrphanRecoveryOutcome.BRAND_LINK_INACTIVE -> return PreparedImport.NotReady("Brand link is no longer active")
                OrphanRecoveryOutcome.MATCHED -> matchedOrphanedOptions = true
                OrphanRecoveryOutcome.NOTHING_MATCHED -> Unit
            }
            preparedData = prepareDataForImportInReadTransaction(
                brandLinkToken = brandLinkToken,
                posProductId = posProductId,
                internalFaireProduct = internalFaireProduct,
                matchOrphanedFaireOptions = false,
            )
        }

        if (preparedData is PreparedData.NotReady) {
            if (matchedOrphanedOptions) {
                return PreparedImport.OnlyOrphanedOptionsMatched
            }
            return PreparedImport.NotReady(preparedData.reason)
        }

        val dataForFaireProductUpdate = (preparedData as PreparedData.Ready).dataForFaireProductUpdate
        val shopifyToFaireImageMatcher = shopifyToFaireImageMatcherFactory.create(internalFaireProduct)
        val productLevelImageByPosOptionId =
            getNewOptionImagesToAddToProductLevelImages(dataForFaireProductUpdate, shopifyToFaireImageMatcher)

        return PreparedImport.Ready(
            dataForFaireProductUpdate = dataForFaireProductUpdate,
            faireProduct = internalFaireProduct,
            productLevelImageByPosOptionId = productLevelImageByPosOptionId,
            batches = VariantImportRequestBatcher.split(
                optionsToCreate = dataForFaireProductUpdate.optionsToCreate,
                optionsToUpdate = dataForFaireProductUpdate.optionsToUpdate,
                unchangedOptionUpdateTokens = dataForFaireProductUpdate.unchangedOptionUpdateTokens,
                maxNewOptionsPerRequest = settings.get(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST),
                isBatchingEnabled = isBatchingEnabled,
            ),
        )
    }

    private fun prepareDataForImportInReadTransaction(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        internalFaireProduct: InternalProduct,
        matchOrphanedFaireOptions: Boolean,
    ): PreparedData {
        return transactor.callPrimaryReadOnly { session ->
            prepareDataForImport(
                session = session,
                brandLinkToken = brandLinkToken,
                posProductId = posProductId,
                internalFaireProduct = internalFaireProduct,
                matchOrphanedFaireOptions = matchOrphanedFaireOptions,
            )
        }
    }

    private fun prepareDataForImport(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        internalFaireProduct: InternalProduct,
        matchOrphanedFaireOptions: Boolean,
    ): PreparedData {
        val importContext = loadImportContext(session, brandLinkToken, posProductId, internalFaireProduct)
            ?: return PreparedData.NotReady("No matched Faire product found")

        val orphanedFaireOptionTokensByPosOptionId =
            if (matchOrphanedFaireOptions) findOrphanedFaireOptions(session, importContext) else mapOf()
        if (orphanedFaireOptionTokensByPosOptionId.isNotEmpty()) {
            val preorderOptions = shopifyPreorderCreateFieldsService.resolve(
                session = session,
                dbBrandLink = importContext.dbBrandLink,
                dbPosProduct = importContext.dbPosProduct,
                posProductOptionIdsToCreate = orphanedFaireOptionTokensByPosOptionId.keys.toList(),
            )
            return PreparedData.OrphanedOptionsFound(
                faireOptionTokensByPosOptionId = orphanedFaireOptionTokensByPosOptionId,
                preorderPosProductOptionIds = preorderOptions?.preorderPosProductOptionIds,
                appliedPreorderPosProductOptionIds = OrphanedVariantImportOptionMatchResolver.createdWithPreorderFields(
                    orphanedFaireOptionTokensByPosOptionId = orphanedFaireOptionTokensByPosOptionId,
                    faireOptions = importContext.faireOnlyProductOptions,
                ),
                staleDatePreorderOptionTokens = OrphanedVariantImportOptionMatchResolver.preorderOptionsWithStaleDates(
                    orphanedFaireOptionTokensByPosOptionId = orphanedFaireOptionTokensByPosOptionId,
                    faireOptions = importContext.faireOnlyProductOptions,
                    currentPreorderFieldsByPosOptionId = preorderOptions?.optionFieldsByPosProductOptionId.orEmpty(),
                ),
            )
        }

        val eligibleDbPosProductOptions = filterEligibleOptions(session, importContext)

        if (eligibleDbPosProductOptions.isEmpty()) {
            return PreparedData.NotReady("No eligible pos product options")
        }

        val (dbPosProductOptionsToUpdate, dbPosProductOptionsToCreate) =
            eligibleDbPosProductOptions.partition { importContext.matchedDbFaireProductOptions.containsKey(it.id) }

        // We only update the Faire product to make the Faire product variation map compatible to the Shopify variation map
        // to allow us to import new variants, if there are no new variants to create, then we don't need to make any
        // changes to the Faire product.
        if (dbPosProductOptionsToCreate.isEmpty()) {
            return PreparedData.NotReady("No new pos product options to create")
        }

        val dataForPosProductUpdate = buildDataForPosProductUpdate(
            session,
            importContext,
            dbPosProductOptionsToUpdate,
            dbPosProductOptionsToCreate,
        )

        return PreparedData.Ready(dataForPosProductUpdate)
    }

    private fun loadMatchedProductTokens(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        targetFaireProductToken: Token<PRODUCT>?,
    ): MatchedProductTokensResult {
        val validationResult = validator.validate(session, brandLinkToken, posProductId, targetFaireProductToken)
        if (validationResult is ValidationResult.Invalid) {
            if (validationResult.warnBrand) {
                warnBrandThatOptionImportIsPausedForPosProduct(posProductId)
            }

            return MatchedProductTokensResult.NotReady(validationResult.reason)
        }

        val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
        val matchedFaireProductTokens = BrandProductOptionMatchQueries.getMatchedFaireBrandProductTokens(
            session = session,
            brandLinkId = dbBrandLink.id,
            posProductId = posProductId,
        ) + setOfNotNull(targetFaireProductToken)

        if (matchedFaireProductTokens.size != 1) {
            return MatchedProductTokensResult.NotReady("No matched Faire product found")
        }

        return MatchedProductTokensResult.Ready(
            brandToken = dbBrandLink.faire_brand.token,
            faireProductToken = matchedFaireProductTokens.single(),
        )
    }

    private fun loadImportContext(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        internalFaireProduct: InternalProduct,
    ): ImportContext? {
        val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)
        val dbPosProduct = session.load(posProductId)
        val matchedDbFaireProductOptions = BrandProductOptionMatchQueries
            .getByPosOptionIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                posOptionIds = dbPosProduct.options.filterNot { it.deleted }.map { it.id },
            )
            .asSequence()
            .filter { it.match_status == MatchStatus.MATCHED }
            .associateBy { it.pos_product_option!!.id }
            .mapValues { it.value.faire_product_option }

        val matchedOptionTokens = matchedDbFaireProductOptions.values.mapToSet { it.token }
        val faireOnlyProductOptions = internalFaireProduct.options
            .filter { it.lifecycleState != SOFT_DELETED }
            .filter { it.token?.toToken() !in matchedOptionTokens }

        return ImportContext(
            dbBrandLink = dbBrandLink,
            dbPosProduct = dbPosProduct,
            matchedDbFaireProductOptions = matchedDbFaireProductOptions,
            internalFaireProduct = internalFaireProduct,
            faireOnlyProductOptions = faireOnlyProductOptions,
        )
    }

    private fun filterEligibleOptions(session: ReadSession, importContext: ImportContext): List<DbPosProductOption> {
        return importContext.dbPosProduct.options
            .filter { dbPosProductOption ->
                eligibilityChecker.isPosProductOptionEligibleForImportOrVariationUpdate(
                    session = session,
                    dbPosProductOption = dbPosProductOption,
                    dbBrandLink = importContext.dbBrandLink,
                    internalFaireProduct = importContext.internalFaireProduct,
                    matchedDbFaireBrandProductOption = importContext.matchedDbFaireProductOptions[dbPosProductOption.id],
                    matchedFaireBrandProductOptionTokens = importContext.matchedDbFaireProductOptions.values.mapToSet { it.token },
                )
            }
    }

    private fun findOrphanedFaireOptions(
        session: ReadSession,
        importContext: ImportContext,
    ): Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>> {
        val idempotenceTokenPrefix = generateIdempotenceTokenPrefix(session, importContext)
        val unmatchedFaireOptionsByIdempotenceToken = importContext.faireOnlyProductOptions
            .filter { it.idempotenceToken != null && it.token != null }
            .associateBy { it.idempotenceToken }
        if (unmatchedFaireOptionsByIdempotenceToken.isEmpty()) {
            return mapOf()
        }

        val candidateFaireOptionTokensByPosOptionId = importContext.dbPosProduct.options
            .filter { !it.deleted && it.id !in importContext.matchedDbFaireProductOptions }
            .mapNotNull { dbPosProductOption ->
                val expectedIdempotenceToken = variantImportIdempotenceToken(
                    idempotenceTokenPrefix = idempotenceTokenPrefix,
                    posProductOptionExternalId = dbPosProductOption.external_id,
                    lastMadeAvailableAt = dbPosProductOption.lastMadeAvailableAt(),
                )
                unmatchedFaireOptionsByIdempotenceToken[expectedIdempotenceToken]?.let { faireOption ->
                    dbPosProductOption to faireOption.token!!.toToken<PRODUCT_OPTION>()
                }
            }
        if (candidateFaireOptionTokensByPosOptionId.isEmpty()) {
            return mapOf()
        }

        val existingMatchesByFaireOptionToken = BrandProductOptionMatchQueries
            .findByFaireOptionTokens(
                session = session,
                brandLinkId = importContext.dbBrandLink.id,
                faireOptionTokens = candidateFaireOptionTokensByPosOptionId.map { it.second },
            )
            .associateBy { it.faireProductOptionToken }
        val matchedFaireOptionTokens = importContext.matchedDbFaireProductOptions.values.mapToSet { it.token }
        return candidateFaireOptionTokensByPosOptionId
            .filter { (_, orphanedFaireOptionToken) ->
                val existingMatch = existingMatchesByFaireOptionToken[orphanedFaireOptionToken]
                OrphanedVariantImportOptionMatchResolver.canMatch(
                    existingMatchStatus = existingMatch?.match_status,
                    existingMatchSource = existingMatch?.match_source,
                    existingPosProductOptionId = existingMatch?.posProductOptionId,
                )
            }
            .mapNotNull { (dbPosProductOption, orphanedFaireOptionToken) ->
                val isEligible = eligibilityChecker.isPosProductOptionEligibleForImportOrVariationUpdate(
                    session = session,
                    dbPosProductOption = dbPosProductOption,
                    dbBrandLink = importContext.dbBrandLink,
                    internalFaireProduct = importContext.internalFaireProduct,
                    matchedDbFaireBrandProductOption = null,
                    matchedFaireBrandProductOptionTokens = matchedFaireOptionTokens + orphanedFaireOptionToken,
                )
                if (isEligible) dbPosProductOption.id to orphanedFaireOptionToken else null
            }
            .toMap()
    }

    private fun matchOrphanedOptions(
        matchedProductTokens: MatchedProductTokensResult.Ready,
        posProductId: Id<DbPosProduct>,
        orphanedOptions: PreparedData.OrphanedOptionsFound,
    ): OrphanRecoveryOutcome {
        logger.warn(
            message = "Matching Faire options that an earlier variant import created but didn't match",
            metadata = mapOf(
                "productToken" to matchedProductTokens.faireProductToken,
                "posProductId" to posProductId,
                "faireOptionTokens" to orphanedOptions.faireOptionTokensByPosOptionId.values,
            ),
        )
        ensureProductReplicationService.checkAndForceProductOptionReplication(
            orphanedOptions.faireOptionTokensByPosOptionId.values.toSet(),
        )

        return transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, matchedProductTokens.brandToken)
                ?: return@callPrimary OrphanRecoveryOutcome.BRAND_LINK_INACTIVE
            val matchableOptions = findStillMatchableOrphanedOptions(
                session = session,
                dbBrandLink = dbBrandLink,
                orphanedFaireOptionTokensByPosOptionId = orphanedOptions.faireOptionTokensByPosOptionId,
            )
            if (matchableOptions.isNotEmpty()) {
                saveMatchesForImportedOptions(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    faireProductToken = matchedProductTokens.faireProductToken,
                    faireOptionTokensByPosOptionId = matchableOptions,
                    preorderPosProductOptionIds = orphanedOptions.preorderPosProductOptionIds,
                    appliedPreorderPosProductOptionIds = orphanedOptions.appliedPreorderPosProductOptionIds,
                )
                publishPushForStalePreorderDates(
                    brandLinkToken = dbBrandLink.token,
                    faireProductToken = matchedProductTokens.faireProductToken,
                    staleDatePreorderOptionTokens = orphanedOptions.staleDatePreorderOptionTokens
                        .filterToSet { it in matchableOptions.values },
                )
            }
            if (matchableOptions.isEmpty()) OrphanRecoveryOutcome.NOTHING_MATCHED else OrphanRecoveryOutcome.MATCHED
        }
    }

    private fun findStillMatchableOrphanedOptions(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        orphanedFaireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
    ): Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>> {
        val dbExistingMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
            session = session,
            brandLinkId = dbBrandLink.id,
            faireOptionTokens = orphanedFaireOptionTokensByPosOptionId.values.toList(),
        ) + BrandProductOptionMatchQueries.getByPosOptionIds(
            session = session,
            brandLinkId = dbBrandLink.id,
            posOptionIds = orphanedFaireOptionTokensByPosOptionId.keys,
            matchStatuses = setOf(MatchStatus.MATCHED),
        )
        return OrphanedVariantImportOptionMatchResolver.stillMatchable(
            orphanedFaireOptionTokensByPosOptionId = orphanedFaireOptionTokensByPosOptionId,
            existingMatches = dbExistingMatches.map { dbMatch ->
                OrphanedVariantImportOptionMatchResolver.ExistingMatch(
                    faireOptionToken = dbMatch.faireProductOptionToken,
                    matchStatus = dbMatch.match_status,
                    matchSource = dbMatch.match_source,
                    posProductOptionId = dbMatch.posProductOptionId,
                )
            },
        )
    }

    private fun publishPushForStalePreorderDates(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        faireProductToken: Token<PRODUCT>,
        staleDatePreorderOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        if (staleDatePreorderOptionTokens.isEmpty()) {
            return
        }

        jobPublisher.publish(
            PushPreorderFieldsToFaireJob(
                brandLinkToken = brandLinkToken,
                faireProductToken = faireProductToken,
                becamePreorderOptionTokens = staleDatePreorderOptionTokens,
                preorderOptionTokensToPush = staleDatePreorderOptionTokens,
            ),
        )
    }

    private fun variantImportIdempotenceToken(
        idempotenceTokenPrefix: String,
        posProductOptionExternalId: String,
        lastMadeAvailableAt: DateTime,
    ): String {
        return "${idempotenceTokenPrefix}_${posProductOptionExternalId}_${lastMadeAvailableAt.millis}"
    }

    private fun buildDataForPosProductUpdate(
        session: ReadSession,
        importContext: ImportContext,
        dbPosProductOptionsToUpdateVariations: List<DbPosProductOption>,
        dbPosProductOptionsToImport: List<DbPosProductOption>,
    ): DataForFaireProductUpdate {
        val idempotenceTokenPrefix = generateIdempotenceTokenPrefix(session, importContext)

        val posProductVariationMapAndNames = shopifyToFaireProductConverter.computeVariationMapAndNames(
            session,
            importContext.dbPosProduct.variation_orderings,
            importContext.dbPosProduct.options.filterNot { it.deleted },
        )
        val posProductVariationMap = posProductVariationMapAndNames.variationMap
        val posProductVariationNamesMap = posProductVariationMapAndNames.variationNamesMap
        val mergedVariationMap = FaireProductVariationMapMerger.merge(
            posProductVariationMap = posProductVariationMap,
            faireProductOptions = importContext.internalFaireProduct.options,
            existingFaireVariationMap = importContext.internalFaireProduct.variationMap,
        )

        val builder = DataForFaireProductUpdate.Builder(
            brandToken = importContext.dbBrandLink.faire_brand.token,
            faireProductToken = importContext.internalFaireProduct.token!!.toToken<PRODUCT>(),
            variationMap = mergedVariationMap,
            idempotenceTokenPrefix = idempotenceTokenPrefix,
        )

        prepareUpdateForVariationUpdates(
            session,
            builder,
            dbPosProductOptionsToUpdateVariations,
            importContext.matchedDbFaireProductOptions,
            posProductVariationNamesMap,
            importContext.internalFaireProduct.options
                .filter { it.lifecycleState != SOFT_DELETED }
                .associate { it.token to it.variations },
        )

        val preorderOptionsToCreate = shopifyPreorderCreateFieldsService.resolve(
            session = session,
            dbBrandLink = importContext.dbBrandLink,
            dbPosProduct = importContext.dbPosProduct,
            posProductOptionIdsToCreate = dbPosProductOptionsToImport.map { it.id },
        )
        builder.withPreorderOptionsToCreate(preorderOptionsToCreate)

        prepareUpdateForProductOptionImports(
            session,
            builder,
            dbPosProductOptionsToImport,
            importContext.dbBrandLink,
            posProductVariationNamesMap,
            mergedVariationMap,
            idempotenceTokenPrefix,
            hasTestersForNewOptions = resolveHasTestersForNewOptions(importContext),
            faireProductUnitMultiplier = importContext.internalFaireProduct.unitMultiplier,
            preorderOptionsToCreate = preorderOptionsToCreate,
            faireProductLifecycleState = importContext.internalFaireProduct.lifecycleState,
        )

        prepareUpdateForFaireOnlyProductOptions(
            builder,
            importContext,
            mergedVariationMap,
            posProductVariationNamesMap,
        )

        return builder.build()
    }

    private fun resolveHasTestersForNewOptions(importContext: ImportContext): Boolean {
        val brandToken = importContext.dbBrandLink.faire_brand.token
        return settings.get(brandToken, ENABLE_SHOPIFY_VARIANT_IMPORT_TESTER_INHERITANCE_260924) &&
            NewProductOptionTestersResolver.resolve(
                existingFaireProductOptions = importContext.internalFaireProduct.options,
            )
    }

    private fun prepareUpdateForVariationUpdates(
        session: ReadSession,
        builder: DataForFaireProductUpdate.Builder,
        dbPosProductOptionsToUpdateVariations: List<DbPosProductOption>,
        matchedDbFaireProductOptions: Map<Id<DbPosProductOption>, DbFaireBrandProductOption>,
        variationNamesMap: Map<String, String>,
        currentFaireVariationsByOptionToken: Map<String?, List<InternalProductOption.Variation>>,
    ) {
        for (dbPosProductOption in dbPosProductOptionsToUpdateVariations) {
            val dbFaireBrandProductOption = matchedDbFaireProductOptions.getValue(dbPosProductOption.id)
            val variations = dbPosProductOption.variations.map { variation ->
                ProductVariation(
                    name = variationNamesMap.getValue(variation.name),
                    value_ = variation.value,
                )
            }
            builder.addOptionToUpdate(
                update = BrandProductOptionUpdate(
                    token = dbFaireBrandProductOption.token.id,
                    variations = variations,
                    updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                        .add(BrandProductOptionUpdate::variations)
                        .build(),
                ),
                isUnchanged = UnchangedVariationUpdateDetector.isUnchanged(
                    requestedVariations = variations,
                    currentVariations = currentFaireVariationsByOptionToken[dbFaireBrandProductOption.token.id],
                ),
            )
        }
    }

    private fun prepareUpdateForProductOptionImports(
        session: ReadSession,
        builder: DataForFaireProductUpdate.Builder,
        dbPosProductOptionsToImport: List<DbPosProductOption>,
        dbBrandLink: DbBrandLink,
        variationNamesMap: Map<String, String>,
        variationMap: ProductVariationMap,
        idempotenceTokenPrefix: String,
        hasTestersForNewOptions: Boolean,
        faireProductUnitMultiplier: Long?,
        preorderOptionsToCreate: PreorderOptionsToCreate?,
        faireProductLifecycleState: Product.LifecycleState?,
    ) {
        val lifecycleStateForNewOptions = if (dbBrandLink.importProductsToFaireAs == ProductCreationLifecycleState.DRAFT) {
            Product.LifecycleState.UNPUBLISHED
        } else {
            Product.LifecycleState.PUBLISHED
        }

        for (dbPosProductOption in dbPosProductOptionsToImport) {
            val preorderFields = preorderOptionsToCreate?.optionFieldsFor(dbPosProductOption.id)
            val update = shopifyToFaireProductConverter.buildBrandProductOptionUpdateForOptionCreation(
                session,
                dbPosProductOption,
                idempotencePrefix = idempotenceTokenPrefix,
                dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                variationNamesMap = variationNamesMap,
                isDefault = variationMap.entries.isEmpty(),
                lifecycleState = if (
                    startsAsDraftOnNonDraftProduct(
                        preorderFields = preorderFields,
                        isFlaggedForReview = preorderOptionsToCreate?.draftForReviewPosProductOptionIds.orEmpty()
                            .contains(dbPosProductOption.id),
                        faireProductLifecycleState = faireProductLifecycleState,
                    )
                ) {
                    Product.LifecycleState.DRAFT
                } else {
                    lifecycleStateForNewOptions
                },
                hasTesters = hasTestersForNewOptions,
                faireProductUnitMultiplier = faireProductUnitMultiplier,
                preorderFields = preorderFields,
            )

            // Append the lastMadeAvailableAt timestamp to make the idempotence token unique per option creation time.
            // This enables reimporting POS product options to Faire when the POS product is made available to the integration
            // again.
            val updateWithTimestamp = update.copy(
                idempotenceToken = variantImportIdempotenceToken(
                    idempotenceTokenPrefix = idempotenceTokenPrefix,
                    posProductOptionExternalId = dbPosProductOption.external_id,
                    lastMadeAvailableAt = dbPosProductOption.lastMadeAvailableAt(),
                ),
            )

            builder.addOptionToCreate(posProductOptionId = dbPosProductOption.id, update = updateWithTimestamp)
        }
    }

    private fun startsAsDraftOnNonDraftProduct(
        preorderFields: PreorderOptionFields?,
        isFlaggedForReview: Boolean,
        faireProductLifecycleState: Product.LifecycleState?,
    ): Boolean {
        return preorderFields != null &&
            (preorderFields.expectedShipDate == null || isFlaggedForReview) &&
            faireProductLifecycleState != Product.LifecycleState.DRAFT
    }

    private fun prepareUpdateForFaireOnlyProductOptions(
        builder: DataForFaireProductUpdate.Builder,
        importContext: ImportContext,
        variationMap: ProductVariationMap,
        variationNamesMap: Map<String, String>,
    ) {
        val variationsByOptionToken = FaireOnlyProductOptionVariationResolver.resolve(
            faireOnlyProductOptions = importContext.faireOnlyProductOptions,
            variationMap = variationMap,
            variationNamesMap = variationNamesMap,
        )

        for ((optionToken, variations) in variationsByOptionToken) {
            builder.addOptionToUpdate(
                BrandProductOptionUpdate(
                    token = optionToken.id,
                    variations = variations,
                    updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                        .add(BrandProductOptionUpdate::variations)
                        .build(),
                ),
            )
        }
    }

    private fun sendBatches(
        preparedImport: PreparedImport.Ready,
        posProductId: Id<DbPosProduct>,
        lockRefresher: RefreshableGlobalLock.LockRefresher?,
    ): ImportResult {
        val dataForFaireProductUpdate = preparedImport.dataForFaireProductUpdate
        val batches = preparedImport.batches
        var currentProductImages = preparedImport.faireProduct.images
        val promotedImages = mutableSetOf<Image>()
        val isLockedImport = lockRefresher != null
        var publishedImageSyncJob = false
        var appliedBatchCount = 0
        var stopReason = VariantImportPartialImportMetric.StopReason.EXCEPTION
        try {
            for ((batchIndex, batch) in batches.withIndex()) {
                if (batchIndex > 0) {
                    lockRefresher?.refreshLockOrThrow()
                }
                val imagesToPromote = batch.optionsToCreate.keys
                    .mapNotNullToSet { preparedImport.productLevelImageByPosOptionId[it] }
                    .filterNot { it in promotedImages }
                val requestImages = VariantImportProductImagesResolver.imagesForRequest(currentProductImages, imagesToPromote)
                val updateResult = sendBatch(
                    dataForFaireProductUpdate = dataForFaireProductUpdate,
                    batch = batch,
                    productImages = requestImages.takeIf { imagesToPromote.isNotEmpty() },
                )
                if (updateResult !is UpdateProductResult.Success) {
                    val stopResult = retriableWhenPartlyApplied(
                        updateResult = updateResult,
                        appliedBatchCount = appliedBatchCount,
                        faireProductToken = dataForFaireProductUpdate.faireProductToken,
                    )
                    stopReason = if (stopResult is UpdateProductResult.TransientFailure) {
                        VariantImportPartialImportMetric.StopReason.TRANSIENT_FAILURE
                    } else {
                        VariantImportPartialImportMetric.StopReason.ERROR
                    }
                    if (isLockedImport && stopResult is UpdateProductResult.TransientFailure) {
                        promotedImages.addAll(imagesToPromote)
                    }
                    publishedImageSyncJob = true
                    maybePublishImageSyncJobForNewProductLevelImages(
                        promotedImages,
                        dataForFaireProductUpdate.brandToken,
                        posProductId,
                    )
                    return ImportResult.fromUpdateProductResult(stopResult)
                }
                appliedBatchCount++

                val updatedFaireProduct = updateResult.response.product!!
                if (updatedFaireProduct.lifecycleState == SOFT_DELETED) {
                    throw SkipJobException("The product has been deleted in the source-of-truth service but has not yet been replicated.")
                }
                promotedImages.addAll(imagesToPromote)
                currentProductImages = updatedFaireProduct.images

                if (batch.optionsToCreate.isNotEmpty()) {
                    lockRefresher?.refreshLockOrThrow()
                    saveFaireProductAndCreateMatchesForNewProductOptions(
                        dataForFaireProductUpdate = dataForFaireProductUpdate,
                        createdOptions = batch.optionsToCreate,
                        updatedFaireProduct = updatedFaireProduct,
                    )
                }
            }

            lockRefresher?.refreshLockOrThrow()
            publishedImageSyncJob = true
            // If content sync is enabled, and we added a new image, we should publish an image sync job to fix image
            // ordering
            maybePublishImageSyncJobForNewProductLevelImages(promotedImages, dataForFaireProductUpdate.brandToken, posProductId)
            return ImportResult.Imported
        } finally {
            if (VariantImportPartialImportRecorder.recordIfPartial(appliedBatchCount, batches.size, stopReason)) {
                logPartiallyImportedProduct(dataForFaireProductUpdate, appliedBatchCount, batches.size, stopReason)
            }
            if (isLockedImport && !publishedImageSyncJob) {
                runCatching {
                    maybePublishImageSyncJobForNewProductLevelImages(
                        promotedImages,
                        dataForFaireProductUpdate.brandToken,
                        posProductId,
                    )
                }.onFailure { throwable ->
                    logger.warn(
                        throwable = throwable,
                        message = "Failed to publish the image sync job after a batched variant import stopped early",
                        metadata = mapOf(LogMetadataKeys.PRODUCT_TOKEN to dataForFaireProductUpdate.faireProductToken.id),
                    )
                }
            }
        }
    }

    private fun retriableWhenPartlyApplied(
        updateResult: UpdateProductResult,
        appliedBatchCount: Int,
        faireProductToken: Token<PRODUCT>,
    ): UpdateProductResult {
        if (updateResult !is UpdateProductResult.Error || appliedBatchCount == 0) {
            return updateResult
        }
        val failure = updateResult.exception.failure
        if (failure.reason != ApiFailureReason.UNEXPECTED_RESPONSE || failure.httpCode != 500) {
            return updateResult
        }
        return UpdateProductResult.TransientFailure(
            message = "Failed to sync product [$faireProductToken] $PRODUCT_SYNC_TYPE_VARIANT_IMPORT with Faire " +
                "after $appliedBatchCount applied batches; retrying the remaining options.",
            exception = updateResult.exception,
        )
    }

    private fun sendBatch(
        dataForFaireProductUpdate: DataForFaireProductUpdate,
        batch: VariantImportRequestBatch<Id<DbPosProductOption>>,
        productImages: List<Image>?,
    ): UpdateProductResult {
        val updateProductRequest = buildUpdateProductRequest(dataForFaireProductUpdate, batch, productImages)
        val timedResult = clock.timeAction {
            brandProductUpdatesPushService.updateProduct(
                faireProductToken = dataForFaireProductUpdate.faireProductToken,
                updateProductRequest = updateProductRequest,
                productSyncType = PRODUCT_SYNC_TYPE_VARIANT_IMPORT,
            )
        }

        val outcome = when (timedResult.result) {
            is UpdateProductResult.Success -> VariantImportUpdateProductOutcome.SUCCESS
            is UpdateProductResult.TransientFailure -> VariantImportUpdateProductOutcome.TRANSIENT_FAILURE
            is UpdateProductResult.Error -> VariantImportUpdateProductOutcome.ERROR
        }
        VariantImportUpdateProductOptionsMetric.record(
            batch.optionsToCreate.size + batch.optionsToUpdate.size,
            VariantImportUpdateProductOptionsMetric.Labels.REQUEST_KIND withValue batch.kind,
            VariantImportUpdateProductOptionsMetric.Labels.OUTCOME withValue outcome,
        )
        return VariantImportUpdateProductDurationMetric.recordExecutionTime(
            timedResult = timedResult,
            labels = listOf(
                VariantImportUpdateProductDurationMetric.Labels.REQUEST_KIND withValue batch.kind,
                VariantImportUpdateProductDurationMetric.Labels.OUTCOME withValue outcome,
            ),
        )
    }

    private fun logPartiallyImportedProduct(
        dataForFaireProductUpdate: DataForFaireProductUpdate,
        appliedBatchCount: Int,
        batchCount: Int,
        stopReason: VariantImportPartialImportMetric.StopReason,
    ) {
        logger.warn(
            message = "Variant import stopped after some batches; the applied batches stay imported",
            metadata = mapOf(LogMetadataKeys.PRODUCT_TOKEN to dataForFaireProductUpdate.faireProductToken.id) +
                CustomLogDetails.metadata(
                    "appliedBatchCount" to appliedBatchCount,
                    "batchCount" to batchCount,
                    "stopReason" to stopReason,
                ),
        )
    }

    private fun buildUpdateProductRequest(
        dataForFaireProductUpdate: DataForFaireProductUpdate,
        batch: VariantImportRequestBatch<Id<DbPosProductOption>>,
        productImages: List<Image>?,
    ): UpdateProductRequest {
        return UpdateProductRequest(
            product = BrandProductUpdate(
                token = dataForFaireProductUpdate.faireProductToken.id,
                brandToken = dataForFaireProductUpdate.brandToken.id,
                options = batch.optionsToCreate.values + batch.optionsToUpdate,
                variationMap = dataForFaireProductUpdate.variationMap,
                images = productImages.orEmpty(),
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::variationMap)
                    .add(BrandProductUpdate::options)
                    .applyIfNotNull(productImages) {
                        add(BrandProductUpdate::images)
                    }.build(),
            ),
        )
    }

    private fun fetchFaireProduct(
        brandToken: Token<BRAND>,
        faireProductToken: Token<PRODUCT>,
    ): InternalProduct {
        val products = catalogsServiceClient.getProductsForBrandWithCursor(
            brandToken = brandToken.id,
            productTokens = setOf(faireProductToken.id),
            limit = GET_FAIRE_PRODUCTS_MINIMUM_LIMIT,
            includeDeleted = true,
        ).products

        return products.single()
    }

    private fun getNewOptionImagesToAddToProductLevelImages(
        dataForFaireProductUpdate: DataForFaireProductUpdate,
        shopifyToFaireImageMatcher: ShopifyToFaireImageMatcher,
    ): Map<Id<DbPosProductOption>, Image> {
        val imagesToCreateOnProduct = mutableMapOf<Id<DbPosProductOption>, Image>()

        transactor.callPrimaryReadOnly { session ->
            for ((posProductOptionId, optionUpdate) in dataForFaireProductUpdate.optionsToCreate) {
                if (optionUpdate.images.isEmpty()) continue

                val dbPosProductOption = session.load(posProductOptionId)
                val optionImage = optionUpdate.images.first()

                // Find the matching DbPosImageV2 by URL – there should only be 1 pos product option image here so this is
                // a sanity check.
                val dbPosImage = dbPosProductOption.imagesV2.first { it.externalUrl == optionImage.url }

                val foundMatch = existsMatchForPosImageOnFaireProduct(
                    session = session,
                    shopifyToFaireImageMatcher = shopifyToFaireImageMatcher,
                    dbPosImage = dbPosImage,
                )
                if (!foundMatch) {
                    imagesToCreateOnProduct[posProductOptionId] = optionImage
                }
            }
        }

        return imagesToCreateOnProduct
    }

    private fun existsMatchForPosImageOnFaireProduct(
        session: ReadSession,
        shopifyToFaireImageMatcher: ShopifyToFaireImageMatcher,
        dbPosImage: DbPosImageV2,
    ): Boolean {
        val posImageData = ShopifyToFaireImageMatcher.PosImageData.fromDbPosImageV2(session, dbPosImage)
        val matchedFaireImage = shopifyToFaireImageMatcher.findMatchForImage(
            posImageData = posImageData,
            context = ShopifyToFaireImageMatcher.ImageMatchContext.Product,
        )
        return matchedFaireImage != null
    }

    private fun generateIdempotenceTokenPrefix(
        session: ReadSession,
        importContext: ImportContext,
    ): String {
        return "variant_import_${importContext.dbBrandLink.id}_${importContext.dbPosProduct.external_id}"
    }

    private fun saveFaireProductAndCreateMatchesForNewProductOptions(
        dataForFaireProductUpdate: DataForFaireProductUpdate,
        createdOptions: Map<Id<DbPosProductOption>, BrandProductOptionUpdate>,
        updatedFaireProduct: Product,
    ) {
        val idempotenceTokenToFaireProductOption = updatedFaireProduct.options.associateBy { it.idempotenceToken }
        val importedPosOptionIdsToFaireOptionTokens = createdOptions.mapValues { (_, update) ->
            idempotenceTokenToFaireProductOption.getValue(update.idempotenceToken).token!!.toToken<PRODUCT_OPTION>()
        }

        createMatchesForImportedOptions(
            brandToken = dataForFaireProductUpdate.brandToken,
            faireProductToken = dataForFaireProductUpdate.faireProductToken,
            faireOptionTokensByPosOptionId = importedPosOptionIdsToFaireOptionTokens,
            preorderPosProductOptionIds = dataForFaireProductUpdate.preorderPosProductOptionIds,
            appliedPreorderPosProductOptionIds = dataForFaireProductUpdate.appliedPreorderPosProductOptionIds,
        )
    }

    private fun createMatchesForImportedOptions(
        brandToken: Token<BRAND>,
        faireProductToken: Token<PRODUCT>,
        faireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>?,
        appliedPreorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
    ) {
        val newOptionTokens = faireOptionTokensByPosOptionId.values.toSet()
        if (newOptionTokens.isNotEmpty()) {
            ensureProductReplicationService.checkAndForceProductOptionReplication(newOptionTokens)
        }

        transactor.callPrimary { session ->
            saveMatchesForImportedOptions(
                session = session,
                dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!,
                faireProductToken = faireProductToken,
                faireOptionTokensByPosOptionId = faireOptionTokensByPosOptionId,
                preorderPosProductOptionIds = preorderPosProductOptionIds,
                appliedPreorderPosProductOptionIds = appliedPreorderPosProductOptionIds,
            )
        }
    }

    private fun saveMatchesForImportedOptions(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        faireProductToken: Token<PRODUCT>,
        faireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>?,
        appliedPreorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
    ) {
        val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)

        val dbPosProductOptionsById = PosProductOptionQueries.findByIds(
            session = session,
            ids = faireOptionTokensByPosOptionId.keys,
        ).associateBy { it.id }

        val dbFaireProductOptionsByToken = dbFaireBrandProduct.options.associateBy { it.token }

        val dbOptionPairs = faireOptionTokensByPosOptionId.entries.map { (posOptionId, faireOptionToken) ->
            val dbPosProductOption = dbPosProductOptionsById.getValue(posOptionId)
            val dbFaireProductOption = dbFaireProductOptionsByToken.getValue(faireOptionToken)

            Pair(dbFaireProductOption, dbPosProductOption)
        }

        brandProductOptionMatcher.createOrUpdateMatches(
            session = session,
            dbBrandLink = dbBrandLink,
            dbOptionPairs = dbOptionPairs,
            matchSourceData = MatchSourceData.Simple(source = AUTOMATIC_BY_OPTION_IMPORT),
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
    }

    private fun maybePublishImageSyncJobForNewProductLevelImages(
        promotedImages: Set<Image>,
        brandToken: Token<BRAND>,
        posProductId: Id<DbPosProduct>,
    ) {
        if (promotedImages.isEmpty()) {
            return
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!

            // Check if image sync is enabled on the brand link
            if (!dbBrandLink.isImageContentSyncEnabled()) return@callPrimaryReadOnly

            val job = FaireProductImagesChangedJob(
                brandLinkToken = dbBrandLink.token,
                posProductId = posProductId,
                pushAllImages = true,
            )
            jobPublisher.publish(job)
        }
    }

    private fun warnBrandThatOptionImportIsPausedForPosProduct(posProductId: Id<DbPosProduct>) {
        val posLinkToken = transactor.callReplicaReadOnly { session ->
            session.load(posProductId).pos_link.token
        }

        jobPublisher.publish(
            TriggerPostShopifyProductResourceFeedbackJob(
                posLinkToken = posLinkToken,
                posProductId = posProductId,
            ),
        )
    }

    /**
     * Represents the outcome of a product option import operation.
     */
    sealed interface ImportResult {
        /**
         * Indicates that the import completed successfully.
         * All eligible options were imported and the Faire product was updated.
         */
        object Imported : ImportResult

        /**
         * Indicates that the import could not be completed.
         *
         * @property reason Human-readable explanation of why the import failed
         */
        data class NotImported(val reason: String) : ImportResult

        data class LockUnavailable(val reason: String) : ImportResult

        /**
         * Indicates that the import failed due to an error during processing.
         *
         * This is distinct from NotImported, which indicates the import couldn't proceed
         * due to precondition failures. Failed means the import was attempted but encountered
         * an error during execution.
         *
         * @property reason Human-readable explanation of why the import failed
         * @property retriable Whether the operation can be retried. True for transient failures
         *                     (e.g., network timeouts), false for permanent errors (e.g., invalid data)
         */
        data class Failed(
            val reason: String,
            val retriable: Boolean,
            val apiFailureException: ApiFailureException,
        ) : ImportResult

        companion object {
            fun fromUpdateProductResult(updateResult: UpdateProductResult): ImportResult {
                return when (updateResult) {
                    is UpdateProductResult.Success -> Imported
                    is UpdateProductResult.TransientFailure -> Failed(
                        updateResult.message,
                        retriable = true,
                        apiFailureException = updateResult.exception,
                    )
                    is UpdateProductResult.Error -> Failed(
                        updateResult.message,
                        retriable = false,
                        apiFailureException = updateResult.exception,
                    )
                }
            }
        }
    }

    private sealed interface PreparedImport {
        data class Ready(
            val dataForFaireProductUpdate: DataForFaireProductUpdate,
            val faireProduct: InternalProduct,
            val productLevelImageByPosOptionId: Map<Id<DbPosProductOption>, Image>,
            val batches: List<VariantImportRequestBatch<Id<DbPosProductOption>>>,
        ) : PreparedImport

        data class NotReady(val reason: String) : PreparedImport

        object OnlyOrphanedOptionsMatched : PreparedImport
    }

    private enum class OrphanRecoveryOutcome {
        MATCHED,
        NOTHING_MATCHED,
        BRAND_LINK_INACTIVE,
    }

    private sealed interface PreparedData {
        data class Ready(val dataForFaireProductUpdate: DataForFaireProductUpdate) : PreparedData
        data class NotReady(val reason: String) : PreparedData
        data class OrphanedOptionsFound(
            val faireOptionTokensByPosOptionId: Map<Id<DbPosProductOption>, Token<PRODUCT_OPTION>>,
            val preorderPosProductOptionIds: Set<Id<DbPosProductOption>>?,
            val appliedPreorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
            val staleDatePreorderOptionTokens: Set<Token<PRODUCT_OPTION>>,
        ) : PreparedData
    }

    private data class ImportContext(
        val dbBrandLink: DbBrandLink,
        val dbPosProduct: DbPosProduct,
        val matchedDbFaireProductOptions: Map<Id<DbPosProductOption>, DbFaireBrandProductOption>,
        val internalFaireProduct: InternalProduct,
        val faireOnlyProductOptions: List<InternalProductOption>,
    )

    private sealed interface MatchedProductTokensResult {
        data class Ready(
            val brandToken: Token<BRAND>,
            val faireProductToken: Token<PRODUCT>,
        ) : MatchedProductTokensResult

        data class NotReady(val reason: String) : MatchedProductTokensResult
    }

    private data class DataForFaireProductUpdate(
        val brandToken: Token<BRAND>,
        val idempotenceTokenPrefix: String,
        val faireProductToken: Token<PRODUCT>,
        val variationMap: ProductVariationMap,
        val optionsToUpdate: List<BrandProductOptionUpdate>,
        val unchangedOptionUpdateTokens: Set<String>,
        val optionsToCreate: Map<Id<DbPosProductOption>, BrandProductOptionUpdate>,
        val preorderPosProductOptionIds: Set<Id<DbPosProductOption>>?,
        val appliedPreorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
    ) {
        class Builder(
            private val brandToken: Token<BRAND>,
            private val idempotenceTokenPrefix: String,
            private val faireProductToken: Token<PRODUCT>,
            private val variationMap: ProductVariationMap,
        ) {
            private val optionsToUpdate = mutableListOf<BrandProductOptionUpdate>()
            private val unchangedOptionUpdateTokens = mutableSetOf<String>()
            private val optionsToCreate = mutableMapOf<Id<DbPosProductOption>, BrandProductOptionUpdate>()
            private var preorderOptionsToCreate: PreorderOptionsToCreate? = null

            fun addOptionToUpdate(
                update: BrandProductOptionUpdate,
                isUnchanged: Boolean = false,
            ): Builder = apply {
                optionsToUpdate.add(update)
                if (isUnchanged) {
                    unchangedOptionUpdateTokens.add(
                        requireNotNull(update.token) { "Unchanged option updates must target an existing option" },
                    )
                }
            }

            fun addOptionToCreate(
                posProductOptionId: Id<DbPosProductOption>,
                update: BrandProductOptionUpdate,
            ): Builder = apply {
                optionsToCreate[posProductOptionId] = update
            }

            fun withPreorderOptionsToCreate(
                preorderOptionsToCreate: PreorderOptionsToCreate?,
            ): Builder = apply {
                this.preorderOptionsToCreate = preorderOptionsToCreate
            }

            fun build(): DataForFaireProductUpdate = DataForFaireProductUpdate(
                brandToken = brandToken,
                idempotenceTokenPrefix = idempotenceTokenPrefix,
                faireProductToken = faireProductToken,
                variationMap = variationMap,
                optionsToUpdate = optionsToUpdate,
                unchangedOptionUpdateTokens = unchangedOptionUpdateTokens.toSet(),
                optionsToCreate = optionsToCreate.toMap(),
                preorderPosProductOptionIds = preorderOptionsToCreate?.preorderPosProductOptionIds,
                appliedPreorderPosProductOptionIds = preorderOptionsToCreate?.appliedPosProductOptionIds.orEmpty(),
            )
        }
    }
}

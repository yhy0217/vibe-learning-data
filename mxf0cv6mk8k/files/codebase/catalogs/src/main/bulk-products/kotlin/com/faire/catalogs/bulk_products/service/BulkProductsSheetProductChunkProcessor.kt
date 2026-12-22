package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException
import com.faire.api.BadRequestException
import com.faire.api.InternalServiceException
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClient
import com.faire.catalogs.bulk_products.BulkImportImageMatcher
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS
import com.faire.catalogs.bulk_products.ReconciledImages
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.service.BulkImportDraftFallback
import com.faire.catalogs.bulk_products.service.BulkImportDraftOrigin
import com.faire.catalogs.bulk_products.service.BulkProductImportValidationApplier
import com.faire.catalogs.bulk_products.service.BulkProductPriceIncreaseChecker
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MATCHED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MISSING_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_SKIPPED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.InvalidDateFieldsDraftFallback
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PrepackProductCollectionBuilder
import com.faire.catalogs.bulk_products.service.PrepackRejectionReasonExtractor
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.ProductSheetReducedTaxRateResolver
import com.faire.catalogs.bulk_products.service.ProductSheetTaxProfileChange
import com.faire.catalogs.bulk_products.service.PublishOnlyCatalogCheck
import com.faire.catalogs.bulk_products.service.SheetProductChunkProcessor
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.filterNotNullKeys
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.localization.StringTranslator
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.ProductInformationEnhancer
import com.faire.product.ProductTaxProfileReader
import com.faire.product.updateForOptionOrderability
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.faire.service.ServiceException
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Saves a group of spreadsheet rows and records its outcome. A create can commit before the
 * report is written, so retries must be able to finish the same product.
 */
@Singleton
internal class BulkProductsSheetProductChunkProcessor @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val wireAdapter: WireAdapter,
    private val stringTranslator: StringTranslator,
    private val bulkProductImportValidationApplier: BulkProductImportValidationApplier,
    private val bulkImportImageMatcher: BulkImportImageMatcher,
    private val changedRowsDetector: ChangedRowsDetector,
    private val productOrOptionDataParserFactory: ProductOrOptionDataParser.Factory,
    private val productInformationEnhancer: ProductInformationEnhancer,
    private val bulkProductPriceIncreaseChecker: BulkProductPriceIncreaseChecker,
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper,
    private val productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor,
    private val inventoryServiceClient: InventoryServiceClient,
    private val catalogsServiceMigratingBulkProductEditorApisClient: CatalogsServiceMigratingBulkProductEditorApisClient,
    private val pastShipDatePreorderDraftFallbackResolver: PastShipDatePreorderDraftFallbackResolver,
    private val invalidOptionalCellDraftFallbackResolver: InvalidOptionalCellDraftFallbackResolver,
    private val productTaxProfileReader: ProductTaxProfileReader,
    private val internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    private val customLeadTimeWriter: CustomLeadTimeWriter,
    inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory,
) : SheetProductChunkProcessor() {

    private val inventoryIdempotenceTokenComputer by lazy {
        inventoryIdempotenceTokenComputerFactory.create(BulkProductsSheetProductChunkProcessor::class)
    }

    override fun processChunk(
        brandToken: Token<BRAND>,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        importRunType: BulkProductImportRun.ImportType,
        importLogger: ImportLogger,
        productCreationSource: ProductCreationSource,
        importMode: Mode,
        assignedImages: List<AssignedImage>?,
    ) {
        val dryRun = importMode != COMMIT || importRunType == VALIDATION_ONLY
        val productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData }

        if (productOrOptionDataList.all { it.status == ProductOrOptionStatus.DELETED }) {
            try {
                deleteProductAndLogStatus(
                    productOrOptionDataRows = productOrOptionDataRows,
                    productToken = productOrOptionDataList.first().token.orEmpty(),
                    importLogger = importLogger,
                    productCreationSource = productCreationSource,
                    dryRun = dryRun,
                )
            } catch (badRequestException: BadRequestException) {
                importLogger.logRowErrors(productOrOptionDataRows, badRequestException)
            } catch (importException: ImportException) {
                importLogger.logRowErrors(productOrOptionDataRows, importException)
            }
            return
        }

        val coreImprovementsEnabled = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
        if (coreImprovementsEnabled) {
            InvalidDateFieldsDraftFallback.apply(productOrOptionDataRows, stringTranslator)
            InvalidOptionalCells.reconcileNewProductTesterPrices(productOrOptionDataList)
        }
        invalidOptionalCellDraftFallbackResolver.markAsDraftIfNeeded(productOrOptionDataRows)

        val firstProductData = productOrOptionDataList.first()
        val createIdempotenceToken = if (coreImprovementsEnabled && !dryRun && firstProductData.existingProduct == null) {
            "bulk-import:${batchOperationToken.id}:${productOrOptionDataRows.first().rowNumber}"
        } else {
            null
        }
        firstProductData.createIdempotenceToken = createIdempotenceToken

        // Validate parsed data
        val rowGroupHasErrors = bulkProductImportValidationApplier.validate(
            brandToken = brandToken,
            productOrOptionDataList = productOrOptionDataList,
            productOrOptionDataRows = productOrOptionDataRows,
            importLogger = importLogger,
            importRunType = importRunType,
        )

        if (rowGroupHasErrors) {
            return
        }
        invalidOptionalCellDraftFallbackResolver.markAsDraftIfNeeded(productOrOptionDataRows)
        invalidOptionalCellDraftFallbackResolver.logWarnings(productOrOptionDataRows, importLogger)

        if (coreImprovementsEnabled) {
            pastShipDatePreorderDraftFallbackResolver.applyIfNeeded(productOrOptionDataRows, importLogger)
        }

        // Don't attempt to match images if we're running validation only, images will be hand processed
        val reconciledImages = if (importRunType != VALIDATION_ONLY) {
            bulkImportImageMatcher.reconcileImagesAndLogAnyErrors(
                brandToken = brandToken,
                productOrOptionDataRows = productOrOptionDataRows,
                importRunToken = importRunToken,
                productOrOptionDataList = productOrOptionDataList,
                isDraft = productOrOptionDataList.first().status == ProductOrOptionStatus.DRAFT,
                isEdit = productOrOptionDataList.first().existingProduct != null,
                importLogger = importLogger,
                persistImages = !dryRun,
                assignedImages = assignedImages,
            ) ?: return
        } else {
            ReconciledImages()
        }

        val processingWarnings = reconciledImages.processingWarnings
        val imageSavesAsDraft = IMAGE_MISSING_SAVE_AS_DRAFT in processingWarnings ||
            IMAGE_SKIPPED_SAVE_AS_DRAFT in processingWarnings ||
            IMAGE_MATCHED_SAVE_AS_DRAFT in processingWarnings
        if (imageSavesAsDraft) {
            val shouldConvertPublished = productOrOptionDataList.any { data ->
                data.status != ProductOrOptionStatus.DRAFT && data.status != ProductOrOptionStatus.DELETED
            }
            if (shouldConvertPublished) {
                BulkImportDraftFallback.markAsDraft(productOrOptionDataList)
            }
        }

        createOrUpdateProductAndLogStatus(
            productOrOptionDataRows = productOrOptionDataRows,
            brandToken = brandToken,
            fileNamesToImages = reconciledImages.images,
            productOrOptionDataList = productOrOptionDataList,
            dryRun = dryRun,
            importLogger = importLogger,
            productCreationSource = productCreationSource,
            bulkProcessorWarnings = reconciledImages.processingWarnings,
            coreImprovementsEnabled = coreImprovementsEnabled,
            createIdempotenceToken = createIdempotenceToken,
        )
    }

    private fun ProductCollection.itemQuantityCounts(): Map<Pair<String?, Long?>, Int> =
        items.groupingBy { it.productOptionToken to it.quantity }.eachCount()

    // Try to add token field to existing prepacks
    private fun matchExistingPrepacks(
        brandToken: Token<BRAND>,
        product: Product,
        prePacks: List<ProductCollection>,
        prePackMapping: Map<ProductCollection, Int>,
        needsAuthoritativePrepacks: Boolean,
    ): Pair<List<ProductCollection>, Set<Int>> {
        val productToken = product.token
        if (productToken.isNullOrBlank()) return prePacks to prePackMapping.entries.mapToSet { it.value }

        val updatedRows = mutableSetOf<Int>()
        val readPrepacks: KReadOnlySessionCall<List<ProductCollection>> = { session ->
            ProductCollectionQueries.findNonDeletedPrePacksByProductToken(session, productToken.toToken())
                .filter { it.brandToken == brandToken }
                .map { wireAdapter.toWire(it) }
        }
        // A replay can start before the replica sees prepacks committed by the first attempt.
        val existingPrepacks = if (needsAuthoritativePrepacks) {
            transactor.callPrimaryReadOnly(block = readPrepacks)
        } else {
            transactor.callReplicaReadOnly(readPrepacks)
        }
        return prePacks.map { prePack ->
            val existingPrepack = existingPrepacks.firstOrNull {
                it.itemQuantityCounts() == prePack.itemQuantityCounts()
            }
            if (existingPrepack?.token == null || existingPrepack.isUpdate(prePack)) {
                updatedRows.add(prePackMapping.getValue(prePack))
            }
            prePack.copy(
                token = existingPrepack?.token,
                name = existingPrepack?.name,
                image = existingPrepack?.image,
                description = existingPrepack?.description,
                state = prePack.state,
            )
        } to updatedRows
    }

    // Checks if there are any changes to the prePack
    private fun ProductCollection.isUpdate(other: ProductCollection): Boolean {
        return (retailPriceCents != null && other.retailPriceCents != null && retailPriceCents != other.retailPriceCents) ||
            (
                wholesalePriceCents != null && other.wholesalePriceCents != null
                    && wholesalePriceCents != other.wholesalePriceCents
                ) ||
            (
                state != other.state &&
                    // ignore DRAFT -> ARCHIVED
                    !(other.state == ProductCollection.State.ARCHIVED && state == ProductCollection.State.DRAFT)
                )
    }

    private fun createOrUpdateProductAndLogStatus(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        brandToken: Token<BRAND>,
        fileNamesToImages: Map<String, Image>,
        productOrOptionDataList: List<ProductOrOptionData>,
        dryRun: Boolean,
        importLogger: ImportLogger,
        productCreationSource: ProductCreationSource,
        bulkProcessorWarnings: Set<BulkProductsProcessingWarning>,
        coreImprovementsEnabled: Boolean,
        createIdempotenceToken: String?,
    ) {
        val productToken = productOrOptionDataList.first().token

        var originalProduct = productOrOptionDataList.first().existingProduct
            ?: Product(brandToken = brandToken.id)

        if (originalProduct.token != null) {
            transactor.callPrimaryReadOnly { session ->
                originalProduct = productInformationEnhancer.enhanceProductWithTranslationOverrides(
                    session,
                    originalProduct,
                )
            }
        }

        val parser = productOrOptionDataParserFactory.create(originalProduct, fileNamesToImages)
        val parseResult = try {
            parser.parse(productOrOptionDataList)
        } catch (badRequestException: BadRequestException) {
            importLogger.logRowErrors(productOrOptionDataRows, badRequestException)
            return
        } catch (exception: ImportException) {
            importLogger.logRowErrors(productOrOptionDataRows, exception)
            return
        }

        for ((rowIndex, warning) in parseResult.warnings) {
            importLogger.logRowWarning(productOrOptionDataRows[rowIndex], warning)
        }

        val modifiedInventoryQuantities = parseResult.inventoryMapping
        // Currently, we can only create a product or product option with inventory units if productOption.availableUnits
        // is set. So we have to keep augmenting inventory for now.
        val modifiedProduct = parseResult.product.augmentWithInventory(originalProduct, modifiedInventoryQuantities)
        val prePackSpecs = parseResult.prepacks

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult).toMutableSet()
        val hasProductOrOptionsBeenUpdated = changedRows.isNotEmpty()

        val maxOptionsPerProduct = settings.get(BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS)
        val optionsFromPrepack = prePackSpecs.sumOf { it.sizesAndQuantities.size }
        if (modifiedProduct.options.size + optionsFromPrepack > maxOptionsPerProduct) {
            importLogger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError("xlsx_bulk_uploader.error.exceeded_max_options", maxOptionsPerProduct),
            )
            return
        }

        if (dryRun) {
            logMissingImageDraftWarningIfNeeded(productOrOptionDataRows, importLogger, bulkProcessorWarnings)
            logMatchedImageDraftWarningIfNeeded(productOrOptionDataRows, importLogger, bulkProcessorWarnings)
            importLogger.logDryRunRowNotes(productOrOptionDataRows)
            return
        }

        return try {
            val createdOrUpdatedProduct = when {
                modifiedProduct.token == null -> {
                    val productToCreate = createIdempotenceToken
                        ?.let { modifiedProduct.copy(idempotenceToken = it) }
                        ?: modifiedProduct
                    writeRetryingPublishOnlyChecksAsDraft(
                        product = productToCreate,
                        canRetryAsDraft = coreImprovementsEnabled,
                        productOrOptionDataRows = productOrOptionDataRows,
                        importLogger = importLogger,
                    ) { product ->
                        catalogsCRUDApiHelper.createProduct(
                            request = CreateProductRequest(
                                product = product
                                    .withoutLegacySaleStateFields()
                                    .toBrandProductUpdate()
                                    .copy(customizationsV2 = product.customizationsV2),
                                source = productCreationSource.toProto(),
                            ),
                        ).product!!
                    }
                }
                hasProductOrOptionsBeenUpdated -> {
                    bulkProductPriceIncreaseChecker.checkAndRecordPriceIncrease(
                        brandToken = brandToken,
                        originalProduct = originalProduct,
                        modifiedProduct = modifiedProduct,
                    )

                    val inventoryUpdatesByToken = getInventoryByProductOptionTokenFromKeyMap(
                        inventoryQuantitiesByProductOptionKey = modifiedInventoryQuantities,
                        product = modifiedProduct,
                    )

                    resetInventory(
                        modifiedProduct = modifiedProduct,
                        inventoryUpdatesByToken = inventoryUpdatesByToken,
                        productCreationSource = productCreationSource,
                    )
                    writeRetryingPublishOnlyChecksAsDraft(
                        product = modifiedProduct,
                        canRetryAsDraft = coreImprovementsEnabled && originalProduct.lifecycleState == DRAFT,
                        productOrOptionDataRows = productOrOptionDataRows,
                        importLogger = importLogger,
                    ) { product ->
                        updateProduct(modifiedProduct = product, productCreationSource = productCreationSource)
                    }
                }
                else -> originalProduct
            }

            logMissingImageDraftWarningIfNeeded(productOrOptionDataRows, importLogger, bulkProcessorWarnings)
            logMatchedImageDraftWarningIfNeeded(productOrOptionDataRows, importLogger, bulkProcessorWarnings)

            applyReducedTaxRateToProduct(
                brandToken = brandToken,
                product = createdOrUpdatedProduct,
                incomingSheetRate = parseResult.reducedTaxRate,
            )
            val fulfillmentUpdatedRows = applyFulfillmentPreferences(
                brandToken = brandToken,
                product = createdOrUpdatedProduct,
                productOrOptionDataList = productOrOptionDataList,
                productOptionMapping = parseResult.productOptionMapping,
            )
            val leadTimeUpdatedRows = customLeadTimeWriter.write(
                product = createdOrUpdatedProduct,
                parseResult = parseResult,
                productOrOptionDataRows = productOrOptionDataRows,
                importLogger = importLogger,
            )

            if (createdOrUpdatedProduct.taxonomyType == null) {
                importLogger.logRowWarning(
                    row = productOrOptionDataRows.first(),
                    warning = stringTranslator.getWarning("xlsx_bulk_uploader.warning.no_taxonomy_type"),
                )
            }

            val prepackUpdateResult = applyPrepackUpdates(
                prePackSpecs = prePackSpecs,
                createdOrUpdatedProduct = createdOrUpdatedProduct,
                brandToken = brandToken,
                prePackMapping = parseResult.prepackMapping,
                productCreationSource = productCreationSource,
                productOrOptionDataRows = productOrOptionDataRows,
                importLogger = importLogger,
                needsAuthoritativePrepacks = modifiedProduct.token == null && createIdempotenceToken != null,
            )

            changedRows += fulfillmentUpdatedRows
            changedRows += leadTimeUpdatedRows
            changedRows += prepackUpdateResult.updatedRows
            logProducts(
                productOrOptionDataRows = productOrOptionDataRows,
                changedRowNumbers = changedRows,
                productToken = productToken,
                newOrEditedProduct = prepackUpdateResult.product,
                importLogger = importLogger,
                productOrOptionDataList = productOrOptionDataList,
                persistDraftOrigin = coreImprovementsEnabled,
            )
        } catch (badRequestException: BadRequestException) {
            importLogger.logRowErrors(productOrOptionDataRows, badRequestException)
        } catch (serviceException: ServiceException) {
            importLogger.logRowErrors(productOrOptionDataRows, serviceException)
        } catch (importException: ImportException) {
            importLogger.logRowErrors(productOrOptionDataRows, importException)
        } catch (internalServiceException: InternalServiceException) {
            importLogger.logRowErrors(productOrOptionDataRows, internalServiceException)
        }
    }

    private fun logMissingImageDraftWarningIfNeeded(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        bulkProcessorWarnings: Set<BulkProductsProcessingWarning>,
    ) {
        if (!bulkProcessorWarnings.contains(IMAGE_MISSING_SAVE_AS_DRAFT)) return
        val productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData }
        BulkImportDraftFallback.logWarning(
            productOrOptionDataRows = productOrOptionDataRows,
            importLogger = importLogger,
            warning = BulkImportDraftIssueNotes.missingImageWarning(stringTranslator, productOrOptionDataList),
        )
    }

    private fun logMatchedImageDraftWarningIfNeeded(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        bulkProcessorWarnings: Set<BulkProductsProcessingWarning>,
    ) {
        if (IMAGE_MATCHED_SAVE_AS_DRAFT !in bulkProcessorWarnings) return
        BulkImportDraftFallback.logWarning(
            productOrOptionDataRows = productOrOptionDataRows,
            importLogger = importLogger,
            warning = BulkImportDraftIssueNotes.matchedImageWarning(stringTranslator),
        )
    }

    private fun getInventoryByProductOptionTokenFromKeyMap(
        inventoryQuantitiesByProductOptionKey: Map<String, InventoryQuantity>,
        product: Product,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        return inventoryQuantitiesByProductOptionKey.mapKeys { entry ->
            product.getFirstOptionWithMatchingKey(entry.key)?.token?.toToken<PRODUCT_OPTION>()
        }.filterNotNullKeys()
    }

    private fun writeRetryingPublishOnlyChecksAsDraft(
        product: Product,
        canRetryAsDraft: Boolean,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        write: (Product) -> Product,
    ): Product {
        if (!canRetryAsDraft || product.lifecycleState == DRAFT) return write(product)

        val failure = try {
            return write(product)
        } catch (serviceException: ServiceException) {
            serviceException
        } catch (apiException: ApiException) {
            apiException
        }
        val check = PublishOnlyCatalogCheck.forWriteFailure(failure) ?: throw failure
        val draftProduct = write(product.copy(lifecycleState = DRAFT))
        BulkImportDraftFallback.logWarning(productOrOptionDataRows, importLogger, check.warning(stringTranslator))
        return draftProduct
    }

    private fun resetInventory(
        modifiedProduct: Product,
        inventoryUpdatesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        productCreationSource: ProductCreationSource,
    ) {
        if (inventoryUpdatesByToken.isEmpty()) return

        inventoryServiceClient.resetInventoryUnits(
            idempotenceToken = inventoryIdempotenceTokenComputer.computeIdempotenceToken(
                operation = "update-on-hand-inventory",
                productToken = modifiedProduct.token!!.toToken(),
            ),
            productToken = modifiedProduct.token!!.toToken(),
            quantities = inventoryUpdatesByToken.map { (token, quantity) ->
                InventoryServiceClient.OptionQuantity(
                    productOptionToken = token,
                    onHandQuantity = quantity,
                    committedQuantity = null,
                )
            },
            changeSource = productCreationSource,
        )
    }

    private fun updateProduct(modifiedProduct: Product, productCreationSource: ProductCreationSource): Product {
        return catalogsCRUDApiHelper.updateProduct(
            request = UpdateProductRequest(
                product = modifiedProduct.withoutLegacySaleStateFields()
                    .toBrandProductUpdate()
                    .copy(customizationsV2 = modifiedProduct.customizationsV2)
                    .updateForOptionOrderability(),
                source = productCreationSource.toProto(),
                pricesUpdateStrategy = UpdateProductRequest.PriceUpdateStrategy.REPLACE,
                taxonomyTypeSourceStatus = SPECIFIED_BY_BRAND,
            ),
        ).product!!
    }

    private fun applyPrepackUpdates(
        prePackSpecs: List<PrePackSpec>,
        createdOrUpdatedProduct: Product,
        brandToken: Token<BRAND>,
        prePackMapping: Map<PrePackSpec, Int>,
        productCreationSource: ProductCreationSource,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        needsAuthoritativePrepacks: Boolean,
    ): PrepackUpdateResult {
        if (prePackSpecs.isEmpty()) return PrepackUpdateResult(setOf(), createdOrUpdatedProduct)

        val prePacks = PrepackProductCollectionBuilder.build(createdOrUpdatedProduct, prePackSpecs)
        val (collectionsToCreateOrUpdate, updatedPrePackRows) = matchExistingPrepacks(
            brandToken = brandToken,
            product = createdOrUpdatedProduct,
            prePacks = prePacks,
            prePackMapping = prePackSpecs.mapIndexed { index, spec ->
                prePacks[index] to prePackMapping.getValue(spec)
            }.toMap(),
            needsAuthoritativePrepacks = needsAuthoritativePrepacks,
        )
        if (updatedPrePackRows.isEmpty()) return PrepackUpdateResult(setOf(), createdOrUpdatedProduct)

        val rejectionReasons = createOrUpdatePrepacksCatchingRejections(
            collectionsToCreateOrUpdate = collectionsToCreateOrUpdate,
            catchRejections = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008),
        )
        if (rejectionReasons.isEmpty()) {
            return PrepackUpdateResult(updatedPrePackRows, createdOrUpdatedProduct)
        }

        val draftProduct = catalogsCRUDApiHelper.updateProduct(
            request = UpdateProductRequest(
                product = createdOrUpdatedProduct
                    .withoutLegacySaleStateFields()
                    .copy(lifecycleState = DRAFT)
                    .toBrandProductUpdate()
                    .copy(customizationsV2 = createdOrUpdatedProduct.customizationsV2),
                source = productCreationSource.toProto(),
                taxonomyTypeSourceStatus = SPECIFIED_BY_BRAND,
            ),
        ).product!!
        BulkImportDraftFallback.logWarning(
            productOrOptionDataRows = productOrOptionDataRows,
            importLogger = importLogger,
            warning = BulkImportDraftIssueNotes.prepackNotSavedWarning(
                stringTranslator = stringTranslator,
                productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData },
                reason = rejectionReasons.joinToString(" "),
            ),
        )
        return PrepackUpdateResult(updatedPrePackRows, draftProduct)
    }

    private fun createOrUpdatePrepacksCatchingRejections(
        collectionsToCreateOrUpdate: List<ProductCollection>,
        catchRejections: Boolean,
    ): List<String> {
        val (prepacksToCreate, prepacksToUpdate) = collectionsToCreateOrUpdate.partition { it.token == null }
        val updateRejection = if (prepacksToUpdate.isEmpty()) {
            null
        } else {
            rejectionReasonOrNull(catchRejections) {
                catalogsCRUDApiHelper.internalBulkUpdatePrepacks(
                    request = InternalBulkUpdatePrepacksRequest(prepacksToUpdate),
                )
            }
        }
        val createRejection = if (prepacksToCreate.isEmpty()) {
            null
        } else {
            rejectionReasonOrNull(catchRejections) {
                catalogsCRUDApiHelper.internalBulkCreatePrepacks(
                    request = InternalBulkCreatePrepacksRequest(prepacksToCreate),
                )
            }
        }
        return listOfNotNull(updateRejection, createRejection)
    }

    private fun rejectionReasonOrNull(catchRejections: Boolean, call: () -> Unit): String? {
        return try {
            call()
            null
        } catch (e: ApiException) {
            if (!catchRejections) throw e
            PrepackRejectionReasonExtractor.extract(e) ?: throw e
        }
    }

    private fun applyReducedTaxRateToProduct(
        brandToken: Token<BRAND>,
        product: Product,
        incomingSheetRate: ReducedTaxRate?,
    ) {
        val existingRates = currentReducedRates(product)
        val pickerCountry = if (existingRates.size > 1) {
            internalBrandTaxRatesClient.getApplicableTaxCountryForBrand(brandToken)
        } else {
            null
        }
        when (val change = ProductSheetReducedTaxRateResolver.nextProfile(existingRates, incomingSheetRate, pickerCountry)) {
            is ProductSheetTaxProfileChange.Set -> {
                catalogsServiceMigratingBulkProductEditorApisClient.updateProductTaxProfile(
                    request = UpdateProductTaxProfileRequest(
                        productToken = product.token,
                        taxConfiguration = change.taxConfiguration,
                    ),
                )
                invalidateOptionTaxRates(product)
            }
            ProductSheetTaxProfileChange.Clear -> {
                catalogsServiceMigratingBulkProductEditorApisClient.clearProductTaxProfile(
                    request = ClearProductTaxProfileRequest(
                        productToken = product.token,
                    ),
                )
                invalidateOptionTaxRates(product)
            }
            ProductSheetTaxProfileChange.Unchanged -> Unit
        }
    }

    private fun currentReducedRates(product: Product): List<ReducedTaxRate> {
        invalidateOptionTaxRates(product)
        val firstOptionToken = product.options.firstOrNull()?.token?.toToken<PRODUCT_OPTION>()
            ?: return listOf()
        return productTaxProfileReader.getReducedRatesForOptions(setOf(firstOptionToken))
            .getOrElse(firstOptionToken) { listOf() }
    }

    private fun invalidateOptionTaxRates(product: Product) {
        val optionTokens = product.options.mapNotNull { it.token?.toToken<PRODUCT_OPTION>() }
        if (optionTokens.isNotEmpty()) {
            productTaxProfileReader.invalidateReducedRatesForOptions(optionTokens)
        }
    }

    private fun applyFulfillmentPreferences(
        brandToken: Token<BRAND>,
        product: Product,
        productOrOptionDataList: List<ProductOrOptionData>,
        productOptionMapping: Map<String, Int>,
    ): Set<Int> {
        val (updates, updatedRowIndices) = matchExistingFulfillmentPreferences(
            product = product,
            productOrOptionDataList = productOrOptionDataList,
            productOptionMapping = productOptionMapping,
        )
        if (updates.isEmpty()) return setOf()

        productOptionFulfillmentPreferencesAccessor.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = updates,
        )
        return updatedRowIndices
    }

    private fun matchExistingFulfillmentPreferences(
        product: Product,
        productOrOptionDataList: List<ProductOrOptionData>,
        productOptionMapping: Map<String, Int>,
    ): Pair<List<FulfillmentPreferencesUpdate>, Set<Int>> {
        val optionTokensByKey = product.options.mapNotNull { option ->
            val token = option.token ?: return@mapNotNull null
            option.key() to token
        }.toMap()
        if (optionTokensByKey.isEmpty()) return listOf<FulfillmentPreferencesUpdate>() to setOf()

        val existingPreferences = productOptionFulfillmentPreferencesAccessor.getFulfillmentPreferencesByOptionToken(
            optionTokensByKey.values.map { it.toToken() },
        )

        val updates = mutableListOf<FulfillmentPreferencesUpdate>()
        val updatedRowIndices = mutableSetOf<Int>()
        for ((optionKey, optionToken) in optionTokensByKey) {
            val rowIndex = productOptionMapping[optionKey] ?: continue
            val productOrOptionData = productOrOptionDataList[rowIndex]
            val existing = existingPreferences[optionToken.toToken()]
            val rawBarcodes = productOrOptionData.fulfillmentBarcode ?: continue
            val existingBarcodes = existing?.fulfillmentBarcodes.orEmpty()
            val newBarcodes = rawBarcodes.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (newBarcodes.toSet() == existingBarcodes.toSet()) continue

            updatedRowIndices += rowIndex
            updates += FulfillmentPreferencesUpdate(
                productOptionToken = optionToken,
                fulfillmentBarcodes = newBarcodes,
                updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                    .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                    .build(),
            )
        }
        return updates to updatedRowIndices
    }

    private fun deleteProductAndLogStatus(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        productToken: String,
        importLogger: ImportLogger,
        productCreationSource: ProductCreationSource,
        dryRun: Boolean,
    ) {
        if (productToken.isEmpty()) {
            throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_delete_new_product"))
        }
        if (dryRun) {
            importLogger.logDryRunRowNotes(productOrOptionDataRows)
            return
        }
        catalogsCRUDApiHelper.deleteProduct(
            request = DeleteProductRequest(
                productToken = productToken,
                changeSource = productCreationSource.toProto(),
            ),
        )
        transactor.callPrimary { session ->
            for (productRow in productOrOptionDataRows) {
                importLogger.logProductDeleted(
                    session,
                    productRow,
                    productToken = productToken.toToken(),
                )
            }
        }
    }

    private fun logProducts(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        changedRowNumbers: Set<Int>,
        productToken: String?,
        newOrEditedProduct: Product?,
        importLogger: ImportLogger,
        productOrOptionDataList: List<ProductOrOptionData>,
        persistDraftOrigin: Boolean,
    ) {
        val newOrEditedProductToken = newOrEditedProduct!!.token!!.toToken<PRODUCT>()
        if (!productToken.isNullOrEmpty()) {
            transactor.callPrimary { session ->
                for ((index, productRow) in productOrOptionDataRows.withIndex()) {
                    if (changedRowNumbers.contains(index)) {
                        importLogger.logProductUpdated(
                            session,
                            productRow,
                            productToken = newOrEditedProductToken,
                        )
                    } else {
                        importLogger.logProductUnchanged(
                            session,
                            productRow,
                            productToken = newOrEditedProductToken,
                        )
                    }
                }
            }
            return
        }

        val isDraft = newOrEditedProduct.lifecycleState == DRAFT
        val draftOrigin = if (persistDraftOrigin && isDraft) {
            BulkImportDraftOrigin.originForCreateDraft(productOrOptionDataList)
        } else {
            null
        }
        transactor.callPrimary { session ->
            for (productRow in productOrOptionDataRows) {
                importLogger.logProductCreated(
                    session,
                    productRow,
                    productToken = newOrEditedProductToken,
                    isDraft = isDraft,
                    draftOrigin = draftOrigin,
                )
            }
        }
        return
    }
}

private fun Product.augmentWithInventory(originalProduct: Product, inventory: Map<String, InventoryQuantity>): Product {
    val originalProductOptionTokens = originalProduct.options.mapNotNull { it.token }
    return this.copy(
        options = options.map { option ->
            if (originalProductOptionTokens.contains(option.token)) {
                option
            } else {
                option.copy(
                    availableUnits = inventory[option.key()]?.asNullableLong,
                )
            }
        },
    )
}

private data class PrepackUpdateResult(val updatedRows: Set<Int>, val product: Product)

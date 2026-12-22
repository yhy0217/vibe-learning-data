package com.faire.catalogs.bulk_products

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.BadRequestException
import com.faire.api.InternalServiceException
import com.faire.api.isInstanceOf
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClient
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_PREPACK_NOT_SAVED
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.REQUESTED_PREPACK_NOT_SAVED
import com.faire.catalogs.bulk_products.service.BulkProductImportValidationApplier
import com.faire.catalogs.bulk_products.service.BulkProductPriceIncreaseChecker
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunkProcessor
import com.faire.catalogs.bulk_products.service.ChangedRowsDetector
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.InvalidOptionalCellDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PastShipDatePreorderDraftFallbackResolver
import com.faire.catalogs.bulk_products.service.PrePackSpec
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.SizeAndQuantity
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.ProductNameCollisionValidator
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.product.ProductInformationEnhancer
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.getOption
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.ApiError
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRun.Mode.MODE_UNKNOWN
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val PREPACK_REJECTION_REASON = "Prepack could not be activated. Prepacks can’t have testers"
private const val RUN_LOG_WRITE_FAILURE = "Run log write failed"
private const val IMPORTED_PRODUCT_NAME = "New Product with Prepack"
private const val IMPORTED_PRODUCT_ROW = 2

private object BulkProductsSheetProductChunkProcessorTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkProcessorTest {
    @MiskTestModule
    private val module = BulkProductsSheetProductChunkProcessorTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionFulfillmentPreferencesAccessor: ProductOptionFulfillmentPreferencesAccessor

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private val requestRecorder by lazy { CatalogsCRUDApiRequestRecorder(catalogsCRUDApiHelper) }

    private val importLogger = RecordingImportLogger()

    private fun buildProcessor(
        productOrOptionDataParserFactory: ProductOrOptionDataParser.Factory = mockk(relaxed = true),
        productInformationEnhancer: ProductInformationEnhancer = mockk(relaxed = true),
        bulkImportImageMatcher: BulkImportImageMatcher = mockk(relaxed = true),
        changedRowsDetector: ChangedRowsDetector = mockk(relaxed = true),
        transactor: Transactor = this.transactor,
        validationApplier: BulkProductImportValidationApplier = mockk(relaxed = true),
    ): BulkProductsSheetProductChunkProcessor {
        return BulkProductsSheetProductChunkProcessor(
            transactor = transactor,
            settings = settings,
            wireAdapter = wireAdapter,
            stringTranslator = stringTranslator,
            bulkProductImportValidationApplier = validationApplier,
            bulkImportImageMatcher = bulkImportImageMatcher,
            changedRowsDetector = changedRowsDetector,
            productOrOptionDataParserFactory = productOrOptionDataParserFactory,
            productInformationEnhancer = productInformationEnhancer,
            bulkProductPriceIncreaseChecker = mockk<BulkProductPriceIncreaseChecker>(relaxed = true),
            catalogsCRUDApiHelper = requestRecorder.helper,
            productOptionFulfillmentPreferencesAccessor = productOptionFulfillmentPreferencesAccessor,
            inventoryServiceClient = mockk<InventoryServiceClient>(relaxed = true),
            catalogsServiceMigratingBulkProductEditorApisClient = mockk<CatalogsServiceMigratingBulkProductEditorApisClient>(
                relaxed = true,
            ),
            pastShipDatePreorderDraftFallbackResolver = PastShipDatePreorderDraftFallbackResolver(clock, stringTranslator),
            invalidOptionalCellDraftFallbackResolver = InvalidOptionalCellDraftFallbackResolver(stringTranslator),
            productTaxProfileReader = mockk(relaxed = true),
            internalBrandTaxRatesClient = mockk(relaxed = true),
            customLeadTimeWriter = mockk(relaxed = true),
            inventoryIdempotenceTokenComputerFactory = mockk<InventoryIdempotenceTokenComputer.Factory>(relaxed = true),
        )
    }

    private val processor by lazy { buildProcessor() }

    @Test
    fun `deletes an existing product via the catalogs service and logs the deletion`() {
        val product = seedPublishedProduct()
        val row = deletedRow(rowNumber = 0, productToken = product.token.id)

        processChunk(brandToken = product.brandToken, rows = listOf(row))

        val deleteRequests = requestRecorder.takeRequests(DeleteProductRequest::class)
        assertThat(deleteRequests).hasSize(1)
        assertThat(deleteRequests.single().productToken).isEqualTo(product.token.id)

        assertThat(importLogger.deletedProducts).containsExactly(row to product.token)
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `deletes a product once and logs every row for a chunk with multiple rows`() {
        val product = seedPublishedProduct()
        val rows = (0..3).map { rowNumber -> deletedRow(rowNumber = rowNumber, productToken = product.token.id) }

        processChunk(brandToken = product.brandToken, rows = rows)

        val deleteRequests = requestRecorder.takeRequests(DeleteProductRequest::class)
        assertThat(deleteRequests).hasSize(1)
        assertThat(deleteRequests.single().productToken).isEqualTo(product.token.id)

        assertThat(importLogger.deletedProducts).containsExactlyElementsOf(rows.map { it to product.token })
    }

    @Test
    fun `logs a row error instead of calling the catalogs service when the product token is blank`() {
        val row = deletedRow(rowNumber = 0, productToken = null)

        processChunk(brandToken = Token.generate(), rows = listOf(row))

        assertThat(requestRecorder.takeRequests(DeleteProductRequest::class)).isEmpty()
        assertThat(importLogger.deletedProducts).isEmpty()

        val (loggedRows, throwable) = importLogger.rowErrorThrowables.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat(throwable).isInstanceOf(ImportException::class.java)
        assertThat((throwable as ImportException).error)
            .isEqualTo(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_delete_new_product"))
    }

    @Test
    fun `dry run logs a row error for deleting a product with a blank token`() {
        val row = deletedRow(rowNumber = 0, productToken = null)

        processChunk(brandToken = Token.generate(), rows = listOf(row), importMode = DRY_RUN)

        assertThat(requestRecorder.takeRequests(DeleteProductRequest::class)).isEmpty()
        val (loggedRows, throwable) = importLogger.rowErrorThrowables.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat((throwable as ImportException).error)
            .isEqualTo(stringTranslator.getError("xlsx_bulk_uploader.error.cannot_delete_new_product"))
    }

    @Test
    fun `dry run skips deleting an existing product`() {
        val product = seedPublishedProduct()
        val row = deletedRow(rowNumber = 0, productToken = product.token.id)

        processChunk(brandToken = product.brandToken, rows = listOf(row), importMode = DRY_RUN)

        assertThat(requestRecorder.takeRequests(DeleteProductRequest::class)).isEmpty()
        assertThat(importLogger.deletedProducts).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `logs a row error when the catalogs service rejects the delete request`() {
        val product = seedPublishedProduct()
        requestRecorder.throwException(DeleteProductRequest::class) {
            badRequest("Cannot delete product")
        }
        val row = deletedRow(rowNumber = 0, productToken = product.token.id)

        processChunk(brandToken = product.brandToken, rows = listOf(row))

        assertThat(requestRecorder.takeRequests(DeleteProductRequest::class))
            .extracting<String> { it.productToken }
            .containsExactly(product.token.id)

        assertThat(importLogger.deletedProducts).isEmpty()
        val (loggedRows, throwable) = importLogger.rowErrorThrowables.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat(throwable).isInstanceOf(BadRequestException::class.java)
        assertThat(throwable.message).isEqualTo("Cannot delete product")
    }

    private fun deletedRow(rowNumber: Int, productToken: String?): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = rowNumber,
            productOrOptionData = ProductOrOptionData(
                token = productToken,
                status = ProductOrOptionStatus.DELETED,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun processChunk(
        brandToken: Token<BRAND>,
        rows: List<ProductOrOptionDataRow>,
        processor: BulkProductsSheetProductChunkProcessor = this.processor,
        importRunType: BulkProductImportRun.ImportType = BULK_UPLOADER,
        importMode: Mode = COMMIT,
        assignedImages: List<AssignedImage>? = null,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate(),
        batchOperationToken: Token<BATCH_OPERATION> = Token.generate(),
        importLogger: ImportLogger = this.importLogger,
    ) {
        actionScoper.with(mapOf()) {
            processor.processProductRowChunks(
                productOrOptionDataRows = rows,
                brandToken = brandToken,
                importRunToken = importRunToken,
                batchOperationToken = batchOperationToken,
                importRunType = importRunType,
                submittedByUserToken = null,
                importLogger = importLogger,
                importMode = importMode,
                productCreationSource = null,
                assignedImages = assignedImages,
            )
        }
    }

    @Test
    fun `passes the job's assigned images to the image matcher`() {
        val imageMatcherRecording = ImageMatcherRecording()
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )
        val assignedImages = listOf(
            AssignedImage(
                key = "bc-01.jpg",
                rowNumber = 0,
                slot = AssignedImage.PRODUCT_SLOT,
                matcherName = "SKU",
                stayDraft = false,
            ),
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(product),
                bulkImportImageMatcher = recordingBulkImportImageMatcher(imageMatcherRecording),
            ),
            importMode = DRY_RUN,
            assignedImages = assignedImages,
        )

        assertThat(imageMatcherRecording.assignedImages).isEqualTo(assignedImages)
    }

    @Test
    fun `dry run matches images and skips catalog writes`() {
        val imageMatcherRecording = ImageMatcherRecording()
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )
        val recordingMatcher = recordingBulkImportImageMatcher(imageMatcherRecording)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(product),
                bulkImportImageMatcher = recordingMatcher,
            ),
            importMode = DRY_RUN,
        )

        assertThat(imageMatcherRecording.reconcileCalled).isTrue()
        assertThat(imageMatcherRecording.persistImages).isFalse()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        assertThat(requestRecorder.takeRequests(DeleteProductRequest::class)).isEmpty()
    }

    @Test
    fun `unknown mode is treated as a dry run and skips catalog writes`() {
        val imageMatcherRecording = ImageMatcherRecording()
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(product),
                bulkImportImageMatcher = recordingBulkImportImageMatcher(imageMatcherRecording),
            ),
            importMode = MODE_UNKNOWN,
        )

        assertThat(imageMatcherRecording.persistImages).isFalse()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
    }

    @Test
    fun `dry run logs row errors for unmatched image filenames`() {
        val imageMatcherRecording = ImageMatcherRecording(returnNullOnReconcile = true)
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                productImages = listOf("missing.jpg"),
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(product),
                bulkImportImageMatcher = recordingBulkImportImageMatcher(imageMatcherRecording),
            ),
            importMode = DRY_RUN,
        )

        assertThat(imageMatcherRecording.reconcileCalled).isTrue()
        assertThat(importLogger.rowErrors).isNotEmpty()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
    }

    @Test
    fun `validation only import type skips image matching and catalog writes`() {
        val imageMatcherRecording = ImageMatcherRecording()
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(product),
                bulkImportImageMatcher = recordingBulkImportImageMatcher(imageMatcherRecording),
            ),
            importRunType = VALIDATION_ONLY,
            importMode = DRY_RUN,
        )

        assertThat(imageMatcherRecording.reconcileCalled).isFalse()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
    }

    @Test
    fun `validation only import type skips catalog writes even when mode is commit`() {
        val imageMatcherRecording = ImageMatcherRecording()
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(product),
                bulkImportImageMatcher = recordingBulkImportImageMatcher(imageMatcherRecording),
            ),
            importRunType = VALIDATION_ONLY,
            importMode = COMMIT,
        )

        assertThat(imageMatcherRecording.reconcileCalled).isFalse()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).isEmpty()
    }

    @Test
    fun `retry after a run log failure reuses the published product and its prepack despite replica lag`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val createToken = "bulk-import:${batchOperationToken.id}:$IMPORTED_PRODUCT_ROW"
        val emptyReplica = EmptyPrepackReplicaTransactor(transactor)
        val processor = newProductPrepackProcessor(brandToken, emptyReplica)

        assertThatThrownBy {
            processChunk(
                brandToken = brandToken,
                rows = listOf(newPrepackProductRow(brandToken)),
                processor = processor,
                importRunToken = importRunToken,
                batchOperationToken = batchOperationToken,
                importLogger = FailingCreateLogWriter(importLogger),
            )
        }.hasMessage(RUN_LOG_WRITE_FAILURE)
        assertThat(importLogger.createdProducts).isEmpty()
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product!!.idempotenceToken)
            .isEqualTo(createToken)
        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).hasSize(1)
        val originalProductToken = transactor.callPrimaryReadOnly { session ->
            ProductQueries.singleByIdempotenceTokenOrNull(session, brandToken, createToken)!!.token
        }
        val originalPrepackToken = publishedPrepackToken(originalProductToken)

        val retryRow = newPrepackProductRow(brandToken)
        processChunk(
            brandToken = brandToken,
            rows = listOf(retryRow),
            processor = processor,
            importRunToken = importRunToken,
            batchOperationToken = batchOperationToken,
        )

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product!!.idempotenceToken)
            .isEqualTo(createToken)
        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).isEmpty()
        assertThat(requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)).isEmpty()
        assertThat(emptyReplica.readCount).isEqualTo(0)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.key })
            .doesNotContain(CONVERSION_PREPACK_NOT_SAVED, REQUESTED_PREPACK_NOT_SAVED)
        with(importLogger.createdProducts.single()) {
            assertThat(row).isEqualTo(retryRow)
            assertThat(productToken).isEqualTo(originalProductToken)
            assertThat(isDraft).isFalse()
        }
        assertThat(publishedPrepackToken(originalProductToken)).isEqualTo(originalPrepackToken)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findProductTokensByBrandTokenForBrand(session, brandToken))
                .containsExactly(originalProductToken)
            val storedProduct = ProductQueries.singleByIdempotenceTokenOrNull(session, brandToken, createToken)!!
            assertThat(storedProduct.states.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        }
    }

    @Test
    fun `matches a new product's prepacks on the replica when core improvements are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val brandToken = brandBuilderProvider.get().build().token
        val emptyReplica = EmptyPrepackReplicaTransactor(transactor)
        val processor = newProductPrepackProcessor(brandToken, emptyReplica)

        processChunk(brandToken = brandToken, rows = listOf(newPrepackProductRow(brandToken)), processor = processor)

        assertThat(emptyReplica.readCount).isEqualTo(1)
        assertThat(requestRecorder.takeRequests(CreateProductRequest::class).single().product!!.idempotenceToken).isNull()
        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).hasSize(1)
        assertThat(importLogger.createdProducts).hasSize(1)
    }

    @Test
    fun `creates a new prepack via internalBulkCreatePrepacks when no existing prepack matches`() {
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        val prePackSpec = twoSizePrePackSpec(quantity = 2L)

        processChunk(
            brandToken = brandToken,
            rows = listOf(editRow(seeded.product)),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
        )

        val createRequests = requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)
        assertThat(createRequests).hasSize(1)
        assertThat(createRequests.single().prepacks.single().items.map { it.productOptionToken })
            .containsExactly(seeded.sOptionToken.id, seeded.lOptionToken.id)
        assertThat(requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `creates a new prepack instead of updating an existing one when the ratio differs`() {
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        seedExistingPrepack(
            brandToken = brandToken,
            productToken = seeded.product.token!!.toToken(),
            productOptionTokens = listOf(seeded.sOptionToken, seeded.lOptionToken),
            state = ProductCollection.State.PUBLISHED,
            quantityPerOption = 1L,
        )
        val prePackSpec = twoSizePrePackSpec(quantity = 2L)

        processChunk(
            brandToken = brandToken,
            rows = listOf(editRow(seeded.product)),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
        )

        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).hasSize(1)
        assertThat(requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)).isEmpty()
    }

    @Test
    fun `updates an existing prepack when its items are stored in a different order`() {
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken, persistOptionsInReverseOrder = true)
        val existingPrepackToken = seedExistingPrepack(
            brandToken = brandToken,
            productToken = seeded.product.token!!.toToken(),
            productOptionTokens = listOf(seeded.lOptionToken, seeded.sOptionToken),
            state = ProductCollection.State.PUBLISHED,
            quantityPerOption = 2L,
        )
        val prePackSpec = twoSizePrePackSpec(quantity = 2L, status = ProductOrOptionStatus.UNPUBLISHED)

        processChunk(
            brandToken = brandToken,
            rows = listOf(editRow(seeded.product)),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
        )

        val updateRequests = requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)
        assertThat(updateRequests).hasSize(1)
        with(updateRequests.single().prepacks.single()) {
            assertThat(token).isEqualTo(existingPrepackToken.id)
            assertThat(state).isEqualTo(ProductCollection.State.DRAFT)
        }
        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).isEmpty()
    }

    @Test
    fun `updates an existing prepack via internalBulkUpdatePrepacks when its state changes to deleted`() {
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        val existingPrepackToken = seedExistingPrepack(
            brandToken = brandToken,
            productToken = seeded.product.token!!.toToken(),
            productOptionTokens = listOf(seeded.sOptionToken, seeded.lOptionToken),
            state = ProductCollection.State.PUBLISHED,
            quantityPerOption = 2L,
        )
        val prePackSpec = twoSizePrePackSpec(quantity = 2L, status = ProductOrOptionStatus.DELETED)

        processChunk(
            brandToken = brandToken,
            rows = listOf(editRow(seeded.product)),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
        )

        val updateRequests = requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)
        assertThat(updateRequests).hasSize(1)
        with(updateRequests.single().prepacks.single()) {
            assertThat(token).isEqualTo(existingPrepackToken.id)
            assertThat(state).isEqualTo(ProductCollection.State.DELETED)
        }
        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).isEmpty()
    }

    @Test
    fun `does not create a duplicate when existing prepack items are stored in a different order`() {
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken, persistOptionsInReverseOrder = true)
        seedExistingPrepack(
            brandToken = brandToken,
            productToken = seeded.product.token!!.toToken(),
            productOptionTokens = listOf(seeded.lOptionToken, seeded.sOptionToken),
            state = ProductCollection.State.PUBLISHED,
            quantityPerOption = 2L,
        )
        val prePackSpec = twoSizePrePackSpec(quantity = 2L)

        processChunk(
            brandToken = brandToken,
            rows = listOf(editRow(seeded.product)),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
        )

        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).isEmpty()
        assertThat(requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `does not touch an existing prepack when it is omitted from the parsed sheet`() {
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        seedExistingPrepack(
            brandToken = brandToken,
            productToken = seeded.product.token!!.toToken(),
            productOptionTokens = listOf(seeded.sOptionToken, seeded.lOptionToken),
            state = ProductCollection.State.PUBLISHED,
            quantityPerOption = 2L,
        )

        processChunk(
            brandToken = brandToken,
            rows = listOf(editRow(seeded.product)),
            processor = buildPrepackProcessor(parseResultFor(seeded.product)),
        )

        assertThat(requestRecorder.takeRequests(InternalBulkCreatePrepacksRequest::class)).isEmpty()
        assertThat(requestRecorder.takeRequests(InternalBulkUpdatePrepacksRequest::class)).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `saves the product as draft and logs a note when prepack creation is rejected`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        requestRecorder.throwException(InternalBulkCreatePrepacksRequest::class) {
            prepackRejection(PREPACK_REJECTION_REASON)
        }
        val row = editRow(seeded.product)

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, twoSizePrePackSpec(quantity = 2L))),
        )

        val draftRequests = requestRecorder.takeRequests(UpdateProductRequest::class)
        assertThat(draftRequests).hasSize(1)
        assertThat(draftRequests.single().product?.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.no_taxonomy_type"),
            row to stringTranslator.get(
                "xlsx_bulk_uploader.warning.saved_as_draft_prepack_not_saved",
                mapOf("reason" to PREPACK_REJECTION_REASON),
            ),
        )
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `saves the product as draft and logs a note when prepack update is rejected`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        seedExistingPrepack(
            brandToken = brandToken,
            productToken = seeded.product.token!!.toToken(),
            productOptionTokens = listOf(seeded.sOptionToken, seeded.lOptionToken),
            state = ProductCollection.State.PUBLISHED,
            quantityPerOption = 2L,
        )
        requestRecorder.throwException(InternalBulkUpdatePrepacksRequest::class) {
            prepackRejection(PREPACK_REJECTION_REASON)
        }
        val row = editRow(seeded.product)
        val prePackSpec = twoSizePrePackSpec(quantity = 2L, status = ProductOrOptionStatus.UNPUBLISHED)

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
        )

        val draftRequests = requestRecorder.takeRequests(UpdateProductRequest::class)
        assertThat(draftRequests).hasSize(1)
        assertThat(draftRequests.single().product?.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
        assertThat(importLogger.rowWarnings).containsExactly(
            row to stringTranslator.get("xlsx_bulk_uploader.warning.no_taxonomy_type"),
            row to stringTranslator.get(
                "xlsx_bulk_uploader.warning.saved_as_draft_prepack_not_saved",
                mapOf("reason" to PREPACK_REJECTION_REASON),
            ),
        )
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `logs the rejection as a row error without drafting when core improvements are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        requestRecorder.throwException(InternalBulkCreatePrepacksRequest::class) {
            prepackRejection(PREPACK_REJECTION_REASON)
        }
        val row = editRow(seeded.product)

        processChunk(
            brandToken = brandToken,
            rows = listOf(row),
            processor = buildPrepackProcessor(parseResultFor(seeded.product, twoSizePrePackSpec(quantity = 2L))),
        )

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        assertThat(importLogger.rowWarnings)
            .containsExactly(row to stringTranslator.get("xlsx_bulk_uploader.warning.no_taxonomy_type"))
        val (loggedRows, throwable) = importLogger.rowErrorThrowables.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat(throwable).isInstanceOf(InternalServiceException::class.java)
    }

    @Test
    fun `rethrows a server error raised while creating a prepack`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val brandToken = brandBuilderProvider.get().build().token
        val seeded = seedProductWithTwoSizeOptions(brandToken)
        requestRecorder.throwException(InternalBulkCreatePrepacksRequest::class) {
            ApiException.serverError("Internal database error occurred")
        }
        val prePackSpec = twoSizePrePackSpec(quantity = 2L)

        assertThatThrownBy {
            processChunk(
                brandToken = brandToken,
                rows = listOf(editRow(seeded.product)),
                processor = buildPrepackProcessor(parseResultFor(seeded.product, prePackSpec)),
            )
        }.isInstanceOf(ApiException::class.java).hasMessageContaining("Internal database error occurred")

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).isEmpty()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `logs a row error when create product throws ProductValidationException`() {
        requestRecorder.throwException(CreateProductRequest::class) {
            ProductValidationException(
                type = PRE_ORDERABLE_CANNOT_BE_BACKORDERED,
                debugMessage = "Product that is preorderable cannot be backordered",
            )
        }
        val product = Product(name = "Brand New Product")
        val row = ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                name = product.name,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(parseResultFor(product)),
        )

        assertThat(requestRecorder.takeRequests(CreateProductRequest::class)).hasSize(1)
        val (loggedRows, throwable) = importLogger.rowErrorThrowables.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat(throwable).isInstanceOf<ProductValidationException>()
    }

    @Test
    fun `logs a row error when update product throws ProductValidationException`() {
        val original = Product(
            token = Token.generate<PRODUCT>().id,
            name = "Existing Product",
        )
        requestRecorder.throwException(UpdateProductRequest::class) {
            ProductValidationException(
                type = PRE_ORDERABLE_CANNOT_BE_BACKORDERED,
                debugMessage = "Product that is preorderable cannot be backordered",
            )
        }
        val modified = original.copy(name = "Existing Product - Edited")
        val row = editRow(original)

        processChunk(
            brandToken = Token.generate(),
            rows = listOf(row),
            processor = buildParseResultProcessor(
                parseResult = parseResultFor(modified),
                changedRowsDetector = mockk {
                    every { detect(any(), any()) } returns setOf(0)
                },
            ),
        )

        assertThat(requestRecorder.takeRequests(UpdateProductRequest::class)).hasSize(1)
        val (loggedRows, throwable) = importLogger.rowErrorThrowables.single()
        assertThat(loggedRows).containsExactly(row)
        assertThat(throwable).isInstanceOf<ProductValidationException>()
    }

    @Test
    fun `persists fulfillment barcodes`() {
        val brandToken = brandBuilderProvider.get().build().token
        val (product, optionTokens) = seedProductWithSizeOptions(brandToken, "S", "M", "L")
        val sOptionToken = optionTokens[0]
        val mOptionToken = optionTokens[1]
        val lOptionToken = optionTokens[2]

        val rows = listOf(
            fulfillmentPreferencesRow(product, rowNumber = 0, fulfillmentBarcode = "BARCODE_0S", continueSellingWhenOutOfStock = true),
            fulfillmentPreferencesRow(product, rowNumber = 1, fulfillmentBarcode = "BARCODE_0M", continueSellingWhenOutOfStock = false),
            fulfillmentPreferencesRow(product, rowNumber = 2),
        )

        processChunk(
            brandToken = brandToken,
            rows = rows,
            processor = buildParseResultProcessor(
                parseResultFor(product, productOptionMapping = mapOf("S" to 0, "M" to 1, "L" to 2)),
            ),
        )

        with(fulfillmentPreferencesOrNull(sOptionToken)!!) {
            assertThat(fulfillmentBarcodes).containsExactly("BARCODE_0S")
        }
        with(fulfillmentPreferencesOrNull(mOptionToken)!!) {
            assertThat(fulfillmentBarcodes).containsExactly("BARCODE_0M")
        }
        assertThat(fulfillmentPreferencesOrNull(lOptionToken)).isNull()
        assertThat(importLogger.rowErrorThrowables).isEmpty()
    }

    @Test
    fun `sends every comma separated fulfillment barcode`() {
        val brandToken = brandBuilderProvider.get().build().token
        val (product, _) = seedProductWithSizeOptions(brandToken, "S")
        val updates = mutableListOf<FulfillmentPreferencesUpdate>()
        productOptionFulfillmentPreferencesAccessor = mockk {
            every { getFulfillmentPreferencesByOptionToken(any()) } returns mapOf()
            every { updateFulfillmentPreferences(brandToken, any()) } answers { updates += secondArg<List<FulfillmentPreferencesUpdate>>() }
        }

        processChunk(
            brandToken = brandToken,
            rows = listOf(fulfillmentPreferencesRow(product, rowNumber = 0, fulfillmentBarcode = "BARCODE_A, BARCODE_B,,BARCODE_A")),
            processor = buildParseResultProcessor(parseResultFor(product, productOptionMapping = mapOf("S" to 0))),
        )

        with(updates.single()) {
            assertThat(fulfillmentBarcodes).containsExactly("BARCODE_A", "BARCODE_B", "BARCODE_A")
            assertThat(updateMask?.paths).containsExactly("fulfillmentBarcodes")
        }
    }

    @Test
    fun `skips the fulfillment barcode update when the cell lists the existing barcodes in another order`() {
        val brandToken = brandBuilderProvider.get().build().token
        val (product, optionTokens) = seedProductWithSizeOptions(brandToken, "S")
        val optionToken = optionTokens.single()
        val updates = mutableListOf<FulfillmentPreferencesUpdate>()
        productOptionFulfillmentPreferencesAccessor = mockk {
            every { updateFulfillmentPreferences(any(), any()) } answers { updates += secondArg<List<FulfillmentPreferencesUpdate>>() }
            every { getFulfillmentPreferencesByOptionToken(any()) } returns mapOf(
                optionToken to FulfillmentPreferences(
                    productOptionToken = optionToken.id,
                    fulfillmentBarcodes = listOf("BARCODE_A", "BARCODE_B"),
                ),
            )
        }

        processChunk(
            brandToken = brandToken,
            rows = listOf(fulfillmentPreferencesRow(product, rowNumber = 0, fulfillmentBarcode = "BARCODE_B, BARCODE_A")),
            processor = buildParseResultProcessor(parseResultFor(product, productOptionMapping = mapOf("S" to 0))),
        )

        assertThat(updates).isEmpty()
    }

    private fun seedPublishedProduct(): SeededProduct {
        val brandToken = brandBuilderProvider.get().build().token
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brandToken)
        return SeededProduct(token = product.token!!.toToken(), brandToken = brandToken)
    }

    private fun fulfillmentPreferencesOrNull(optionToken: Token<PRODUCT_OPTION>): FulfillmentPreferences? {
        return productOptionFulfillmentPreferencesAccessor.getFulfillmentPreferencesByOptionToken(listOf(optionToken))[
            optionToken,
        ]
    }

    private fun seedProductWithSizeOptions(
        brandToken: Token<BRAND>,
        vararg variationValues: String,
    ): Pair<Product, List<Token<PRODUCT_OPTION>>> {
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addVariations("Size", *variationValues)
            .build(brandToken)
        return product to variationValues.map { product.getOption(it).token!!.toToken<PRODUCT_OPTION>() }
    }

    private fun fulfillmentPreferencesRow(
        product: Product,
        rowNumber: Int,
        fulfillmentBarcode: String? = null,
        continueSellingWhenOutOfStock: Boolean? = null,
    ): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = rowNumber,
            productOrOptionData = ProductOrOptionData(
                existingProduct = product,
                token = product.token,
                status = ProductOrOptionStatus.PUBLISHED,
                fulfillmentBarcode = fulfillmentBarcode,
                continueSellingWhenOutOfStock = continueSellingWhenOutOfStock,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun seedProductWithTwoSizeOptions(
        brandToken: Token<BRAND>,
        persistOptionsInReverseOrder: Boolean = false,
    ): SeededPrepackProduct {
        val sizes = if (persistOptionsInReverseOrder) listOf("L", "S") else listOf("S", "L")
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .publishWithoutDefaultTaxonomyType()
            .addVariations("Size", *sizes.toTypedArray())
            .build(brandToken)
        return SeededPrepackProduct(
            product = product,
            sOptionToken = product.getOption("S").token!!.toToken(),
            lOptionToken = product.getOption("L").token!!.toToken(),
        )
    }

    private fun seedExistingPrepack(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        state: ProductCollection.State,
        quantityPerOption: Long,
    ): Token<PREPACK> {
        return catalogsCRUDApiHelper.internalBulkCreatePrepacks(
            InternalBulkCreatePrepacksRequest(
                prepacks = listOf(
                    ProductCollection(
                        brandToken = brandToken.id,
                        type = ProductCollection.Type.PREPACK,
                        state = state,
                        items = productOptionTokens.map { optionToken ->
                            ProductCollectionItem(
                                productOptionToken = optionToken.id,
                                productToken = productToken.id,
                                brandToken = brandToken.id,
                                quantity = quantityPerOption,
                            )
                        },
                    ),
                ),
            ),
        ).prepacks.single().token!!.toToken()
    }

    private fun twoSizePrePackSpec(quantity: Long, status: ProductOrOptionStatus? = null): PrePackSpec {
        return PrePackSpec(
            styleName = null,
            sizesAndQuantities = listOf(SizeAndQuantity("S", quantity), SizeAndQuantity("L", quantity)),
            status = status,
        )
    }

    private fun parseResultFor(
        product: Product,
        vararg prePackSpecs: PrePackSpec,
        productOptionMapping: Map<String, Int> = mapOf(),
    ): ProductOrOptionDataParser.ParseResult {
        return ProductOrOptionDataParser.ParseResult(
            product = product,
            inventoryMapping = mapOf(),
            prepacks = prePackSpecs.toList(),
            productOptionMapping = productOptionMapping,
            prepackMapping = prePackSpecs.withIndex().associate { (index, spec) -> spec to index },
            reducedTaxRate = null,
            productAttributesModified = false,
            warnings = listOf(),
            customLeadTimeRange = null,
            existingCustomLeadTimeRange = null,
        )
    }

    private fun editRow(product: Product): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = 0,
            productOrOptionData = ProductOrOptionData(
                existingProduct = product,
                token = product.token,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun buildParseResultProcessor(
        parseResult: ProductOrOptionDataParser.ParseResult,
        changedRowsDetector: ChangedRowsDetector = mockk(relaxed = true),
        bulkImportImageMatcher: BulkImportImageMatcher = defaultBulkImportImageMatcher(),
    ): BulkProductsSheetProductChunkProcessor {
        return buildProcessorWithParser(
            parser = mockk { every { parse(any()) } returns parseResult },
            changedRowsDetector = changedRowsDetector,
            bulkImportImageMatcher = bulkImportImageMatcher,
        )
    }

    private fun buildProcessorWithParser(
        parser: ProductOrOptionDataParser,
        changedRowsDetector: ChangedRowsDetector = mockk(relaxed = true),
        bulkImportImageMatcher: BulkImportImageMatcher = defaultBulkImportImageMatcher(),
    ): BulkProductsSheetProductChunkProcessor {
        return buildProcessor(
            productOrOptionDataParserFactory = mockk {
                every { create(any(), any()) } returns parser
            },
            productInformationEnhancer = mockk {
                every { enhanceProductWithTranslationOverrides(any(), any()) } answers { secondArg() }
            },
            bulkImportImageMatcher = bulkImportImageMatcher,
            changedRowsDetector = changedRowsDetector,
        )
    }

    private fun defaultBulkImportImageMatcher(): BulkImportImageMatcher {
        return mockk {
            every {
                reconcileImagesAndLogAnyErrors(any(), any(), any(), any(), any(), any(), any(), any(), any())
            } returns ReconciledImages()
        }
    }

    private fun recordingBulkImportImageMatcher(
        recording: ImageMatcherRecording,
    ): BulkImportImageMatcher {
        return mockk {
            every {
                reconcileImagesAndLogAnyErrors(
                    brandToken = any(),
                    productOrOptionDataRows = any(),
                    importRunToken = any(),
                    productOrOptionDataList = any(),
                    isDraft = any(),
                    isEdit = any(),
                    importLogger = any(),
                    persistImages = any(),
                    assignedImages = any(),
                )
            } answers {
                recording.reconcileCalled = true
                recording.persistImages = invocation.args[7] as Boolean
                recording.assignedImages = invocation.args[8] as List<AssignedImage>?
                if (recording.returnNullOnReconcile) {
                    val logger = invocation.args[6] as ImportLogger
                    val rows = invocation.args[1] as List<ProductOrOptionDataRow>
                    logger.logRowErrors(
                        rows,
                        stringTranslator.getError("xlsx_bulk_uploader.error.failed_to_match_image_file_name"),
                    )
                    null
                } else {
                    ReconciledImages()
                }
            }
        }
    }

    private fun prepackRejection(reason: String): InternalServiceException {
        return ApiException.internalServiceException(ApiError(statusCode = 400, message = reason, localizedMessage = reason))
    }

    private fun buildPrepackProcessor(parseResult: ProductOrOptionDataParser.ParseResult): BulkProductsSheetProductChunkProcessor {
        return buildParseResultProcessor(parseResult)
    }

    private fun newProductPrepackProcessor(
        brandToken: Token<BRAND>,
        processorTransactor: Transactor,
    ): BulkProductsSheetProductChunkProcessor {
        val product = productBuilderProvider.get()
            .setName(IMPORTED_PRODUCT_NAME)
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addVariations("Size", "S", "L")
            .getDraftProduct(brandToken.id)
        val parseResult = parseResultFor(product, twoSizePrePackSpec(quantity = 2L))
        val parser = mockk<ProductOrOptionDataParser> { every { parse(any()) } returns parseResult }
        return buildProcessor(
            productOrOptionDataParserFactory = mockk { every { create(any(), any()) } returns parser },
            bulkImportImageMatcher = defaultBulkImportImageMatcher(),
            transactor = processorTransactor,
            validationApplier = BulkProductImportValidationApplier(
                listOf(ProductNameCollisionValidator(transactor, stringTranslator)),
            ),
        )
    }

    private fun newPrepackProductRow(brandToken: Token<BRAND>): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = IMPORTED_PRODUCT_ROW,
            productOrOptionData = ProductOrOptionData(
                brandToken = brandToken,
                name = IMPORTED_PRODUCT_NAME,
                status = ProductOrOptionStatus.PUBLISHED,
            ),
            rowGroupHasErrors = false,
        )
    }

    private fun publishedPrepackToken(productToken: Token<PRODUCT>): Token<PREPACK> {
        return transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.findPublishedPrePacksByProductToken(session, productToken).single().token
        }
    }

    private data class SeededProduct(val token: Token<PRODUCT>, val brandToken: Token<BRAND>)

    private data class SeededPrepackProduct(
        val product: Product,
        val sOptionToken: Token<PRODUCT_OPTION>,
        val lOptionToken: Token<PRODUCT_OPTION>,
    )
}

private class FailingCreateLogWriter(delegate: ImportLogger) : ImportLogger by delegate {
    override fun logProductCreated(
        session: WriteSession,
        row: ProductOrOptionDataRow,
        productToken: Token<PRODUCT>,
        isDraft: Boolean,
        draftOrigin: BulkProductImportRunLog.DraftOrigin?,
    ) {
        error(RUN_LOG_WRITE_FAILURE)
    }
}

private class EmptyPrepackReplicaTransactor(delegate: Transactor) : Transactor by delegate {
    private val replica = mockk<Transactor> {
        every { callReplicaReadOnly<List<ProductCollection>>(any()) } returns listOf()
    }

    var readCount = 0
        private set

    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T {
        readCount++
        return replica.callReplicaReadOnly(block)
    }
}

private class ImageMatcherRecording(
    val returnNullOnReconcile: Boolean = false,
) {
    var reconcileCalled: Boolean = false
    var persistImages: Boolean? = null
    var assignedImages: List<AssignedImage>? = null
}

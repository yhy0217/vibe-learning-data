package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductExportsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImagesAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.catalogs.bulk_products.service.BulkProductImportStateTransitioner.Companion.IMPORT_RUN_OVERVIEW_JOB_DELAY_SECONDS
import com.faire.catalogs.bulk_products.service.BulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.NUM_HEADERS
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogIterator
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductSheetExtractor
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.toList
import com.faire.common.toToken
import com.faire.core.inject.ActionScoper
import com.faire.core.session.seedMap
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductExportRequest
import com.faire.proto.data.BulkProductExportRequest.ExportType.SELECTED_PRODUCTS
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.ImageBatchUploadResponse
import com.faire.webserver.ExtraMediaTypes
import com.faire.xlsx.cache.CellStyleCache
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.faire.xlsx.sheets.readSheet
import com.google.inject.Key
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.apache.poi.util.LocaleUtil
import org.apache.poi.xssf.streaming.SXSSFRow
import org.apache.poi.xssf.streaming.SXSSFWorkbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Date
import java.util.Optional
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

private const val MAX_IMAGES_PER_UPLOAD = 10
private const val SMALL_IMAGE_PIXELS = 10
private const val ENTITY_LOG_PAGE_SIZE = 10

@Singleton
class TestBulkProductSheetCreator @Inject internal constructor(
    private val columnSetGenerator: BulkProductsColumnSetGenerator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val xlsxReader: XlsxReader,
    private val actionScoper: ActionScoper,
    private val clock: TestClock,
    private val jobPublisher: TestJobPublisher,
    private val productSheetExtractor: ProductSheetExtractor,
    private val entityLevelBulkProductImportRunLogIteratorFactory: EntityLevelBulkProductImportRunLogIterator.Factory,
) {
    fun submitSheetWithProducts(
        brandUser: BrandUserTester,
        productSheetValues: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        val runToken = createImportRunWithProducts(brandUser, productSheetValues)
        imageNames.chunked(MAX_IMAGES_PER_UPLOAD).forEach { uploadImages(brandUser, runToken, it) }
        submitImportRun(brandUser, runToken)
        return runToken
    }

    fun createImportRunWithProducts(
        brandUser: BrandUserTester,
        productSheetValues: List<Map<ProductColumnIdentifier, Any>>,
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        return createImportRun(brandUser, productSheetBytes(brandUser, productSheetValues))
    }

    fun productSheetBytes(
        brandUser: BrandUserTester,
        productSheetValues: List<Map<ProductColumnIdentifier, Any>>,
    ): ByteArray {
        return withBrandScope(brandUser.getBrandToken(), brandUser.localeKey) { getProductSheetBytes(productSheetValues) }
    }

    fun submitSpreadsheet(brandUser: BrandUserTester, spreadsheet: ByteArray): Token<BULK_PRODUCT_IMPORT_RUN> {
        val runToken = createImportRun(brandUser, spreadsheet)
        submitImportRun(brandUser, runToken)
        return runToken
    }

    fun exportProductSheetBytes(brandUser: BrandUserTester, productTokens: List<String>): ByteArray {
        val response = brandUser.action<BrandBulkProductExportsAction>().exportBrandProducts(
            requestBrandToken = brandUser.brandToken,
            productExportRequest = BulkProductExportRequest(exportType = SELECTED_PRODUCTS, productTokens = productTokens),
        )
        val body = Buffer()
        response.body.writeTo(body)
        return body.readByteArray()
    }

    fun exportProductRows(
        brandUser: BrandUserTester,
        productTokens: List<String>,
    ): List<Map<ProductColumnIdentifier, String>> {
        return productRows(brandUser, exportProductSheetBytes(brandUser, productTokens))
    }

    fun productRows(brandUser: BrandUserTester, spreadsheet: ByteArray): List<Map<ProductColumnIdentifier, String>> {
        val sheet = withBrandScope(brandUser.getBrandToken(), brandUser.localeKey) {
            xlsxReader.readSheet(ByteArrayInputStream(spreadsheet), bulkUploaderLocalizedStrings.getProducts())
        }
        val identifierByColumnIndex = sheet.rows[IDENTIFIER_ROW_INDEX].cells
            .mapNotNull { cell -> ProductColumnIdentifier.from(cell.value)?.let { cell.columnIndex to it } }
            .toMap()
        return sheet.rows.drop(NUM_HEADERS).map { row ->
            row.cells
                .mapNotNull { cell -> identifierByColumnIndex[cell.columnIndex]?.let { it to cell.value } }
                .toMap()
        }
    }

    fun editWorkbook(spreadsheet: ByteArray, edit: (XSSFWorkbook) -> Unit): ByteArray {
        val output = ByteArrayOutputStream()
        XSSFWorkbook(ByteArrayInputStream(spreadsheet)).use { workbook ->
            edit(workbook)
            workbook.write(output)
        }
        return output.toByteArray()
    }

    fun createImportRun(brandUser: BrandUserTester, spreadsheet: ByteArray): Token<BULK_PRODUCT_IMPORT_RUN> {
        val response = brandUser.action<BrandBulkProductImportRunsAction>().createBulkProductImportRun(
            requestBrandToken = brandUser.brandToken,
            brandCatalogUpdateRequisitionToken = null,
            mode = null,
            multipartReader = spreadsheetUpload(spreadsheet),
        )
        return response.run!!.token!!.toToken()
    }

    fun updateImportRun(
        brandUser: BrandUserTester,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        spreadsheet: ByteArray,
    ): BulkProductImportRun {
        return brandUser.action<BrandBulkProductImportRunsAction>().updateBulkProductImportRun(
            requestBrandToken = brandUser.brandToken,
            bulkProductImportRunTokenString = runToken.id,
            multipartReader = spreadsheetUpload(spreadsheet),
        ).run!!
    }

    private fun spreadsheetUpload(spreadsheet: ByteArray): MultipartReader {
        return MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "products.xlsx",
                spreadsheet.toRequestBody(ExtraMediaTypes.APPLICATION_SPREADSHEET.toMediaType()),
            )
            .build()
            .toReader()
    }

    fun submitImportRun(brandUser: BrandUserTester, runToken: Token<BULK_PRODUCT_IMPORT_RUN>) {
        brandUser.action<BrandBulkProductImportRunsAction>().submitBulkImportRun(
            requestBrandToken = brandUser.brandToken,
            bulkProductImportRunTokenString = runToken.id,
            mode = null,
        )
        processImportRunOverview()
    }

    fun processImportRunOverview() {
        clock.advance(IMPORT_RUN_OVERVIEW_JOB_DELAY_SECONDS.toLong(), TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
    }

    fun uploadImages(
        brandUser: BrandUserTester,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        imageNames: List<String>,
    ): ImageBatchUploadResponse {
        val upload = MultipartBody.Builder().setType(MultipartBody.FORM)
        for (imageName in imageNames) {
            upload.addFormDataPart("files", imageName, smallPng().toRequestBody("image/png".toMediaType()))
        }
        return brandUser.action<BrandBulkProductImagesAction>().uploadImageBatch(
            requestBrandToken = brandUser.brandToken,
            bulkProductImportRunToken = runToken.id,
            multipartReader = upload.build().toReader(),
        )
    }

    private fun smallPng(): ByteArray {
        val output = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(SMALL_IMAGE_PIXELS, SMALL_IMAGE_PIXELS, BufferedImage.TYPE_INT_RGB), "png", output)
        return output.toByteArray()
    }

    private fun MultipartBody.toReader(): MultipartReader {
        val buffer = Buffer()
        writeTo(buffer)
        return MultipartReader(buffer, boundary)
    }

    fun loadEntityLevelLogs(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<EntityLevelBulkProductImportRunLog> {
        return entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken = brandToken,
            bulkProductImportRunToken = runToken,
            pageSize = ENTITY_LOG_PAGE_SIZE,
        ).toList().flatten()
    }

    fun <T> withBrandScope(brandToken: Token<BRAND>, localeKey: LocaleKey? = null, block: () -> T): T {
        return actionScoper.with(
            mapOf(
                Key.get(object : TypeLiteral<Optional<Token<BRAND>>>() {}) to Optional.of(brandToken),
                Key.get(object : TypeLiteral<Optional<CurrentUserEntity>>() {}) to
                    Optional.of(CurrentUserEntity.Brand(brandToken)),
            ) + localeKey?.seedMap().orEmpty(),
        ) {
            block()
        }
    }

    fun getProductSheetBytes(productSheetValues: List<Map<ProductColumnIdentifier, Any>>): ByteArray {
        val allRowIdentifiers = productSheetValues.flatMap { it.keys }.distinct()
        val columnDefinitions = columnSetGenerator.generateForImporting(allRowIdentifiers.map { it.value })

        val outputStream = ByteArrayOutputStream()
        SXSSFWorkbook().use { workbook ->
            val productSheet = workbook.createSheet(bulkUploaderLocalizedStrings.getProducts())
            columnDefinitions.writeValues(productSheet.createRow(0)) { it.displayName }
            productSheet.createRow(1)
            columnDefinitions.writeValues(productSheet.createRow(2)) { it.identifier.value }

            val cellStyleCache = CellStyleCache(workbook)
            LocaleUtil.setUserTimeZone(TimeZone.getTimeZone("UTC"))

            for ((rowNum, productRowValues) in productSheetValues.withIndex()) {
                val row = productSheet.createRow(rowNum + NUM_HEADERS)
                for ((cellNum, columnDefinition) in columnDefinitions.withIndex()) {
                    val cell = row.createCell(cellNum)
                    when (val cellValue = productRowValues[columnDefinition.identifier] ?: "") {
                        is Int -> cell.setCellValue(cellValue.toDouble())
                        is Double -> cell.setCellValue(cellValue)
                        is Date -> {
                            cell.setCellValue(cellValue)
                            cell.cellStyle = cellStyleCache[CellType.Date.cellStyle]
                        }
                        is String -> cell.setCellValue(cellValue)
                        else -> error("Unexpected cell value")
                    }
                }
            }
            workbook.write(outputStream)
        }
        return outputStream.toByteArray()
    }

    fun getProductSheet(productSheetValues: List<Map<ProductColumnIdentifier, Any>>): UnvalidatedSheet {
        return xlsxReader.readSheet(
            ByteArrayInputStream(getProductSheetBytes(productSheetValues)),
            bulkUploaderLocalizedStrings.getProducts(),
        )
    }

    fun assertProductRowCount(sheet: UnvalidatedSheet, count: Int) {
        assertThat(sheet.rows).hasSize(NUM_HEADERS + count)
    }

    fun ensureColumnsExistInOrder(sheet: UnvalidatedSheet, ids: List<ProductColumnIdentifier>) {
        assertThat(sheet.rows[IDENTIFIER_ROW_INDEX].cells.map { it.value }).containsSubsequence(ids.map { it.value })
    }

    fun projectColumnValues(
        sheet: UnvalidatedSheet,
        vararg columns: ProductColumnIdentifier,
    ): List<Map<ProductColumnIdentifier, String>> {
        val identifierCells = sheet.rows[IDENTIFIER_ROW_INDEX].cells.map { it.value }
        assertThat(identifierCells).containsAll(columns.map { it.value })
        val indexByIdentifier = identifierCells.withIndex().associate { (index, value) ->
            ProductColumnIdentifier.from(value) to index
        }

        return sheet.rows.drop(NUM_HEADERS).map { row ->
            columns.associateWith { column -> row.cells[indexByIdentifier.getValue(column)].value }
        }
    }

    fun getRowValuesForColumns(
        productSheet: UnvalidatedSheet,
        rowNumber: Int,
        columnIdentifiers: Set<ProductColumnIdentifier>,
    ): List<String> {
        val identifierRow = (
            productSheetExtractor.extractIdentifierRow(productSheet, BULK_UPLOADER) as ProductSheetExtractor.ExtractionResult.Success
            ).value
        val valueByColumnIndex = productSheet.rows.first { it.rowNumber == rowNumber }.cells
            .associate { it.columnIndex to it.value }

        return identifierRow.cells
            .filter { ProductColumnIdentifier.from(it.value) in columnIdentifiers }
            .map { cell -> valueByColumnIndex.getValue(cell.columnIndex) }
    }

    private fun List<ColumnDefinition<ProductOrOptionData>>.writeValues(
        row: SXSSFRow,
        value: (ColumnDefinition<ProductOrOptionData>) -> String,
    ) {
        for ((index, columnDefinition) in withIndex()) {
            row.createCell(index).setCellValue(value(columnDefinition))
        }
    }
}

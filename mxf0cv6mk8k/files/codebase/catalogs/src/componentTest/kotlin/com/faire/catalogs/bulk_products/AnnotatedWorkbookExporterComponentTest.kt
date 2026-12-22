package com.faire.catalogs.bulk_products

import com.faire.api.isGone
import com.faire.api.isNotFound
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedFileExport
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookExporter
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookLabels
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookLabelsProvider
import com.faire.catalogs.bulk_products.annotated_workbook.service.ImportRowResult
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.metrics.AnnotatedFileExportMetric
import com.faire.catalogs.bulk_products.metrics.AnnotatedFileExportMetric.Outcome
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ImportResultColumnIdentifier
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.settings.SettingsMutator
import com.google.inject.util.Modules
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

private const val PRODUCTS_SHEET = "Products"
private const val CREATED_NAME = "Created Mug"
private const val FAILED_NAME = "Failed Mug"
private const val UPDATED_NAME = "Updated Mug"
private const val MISSING_DESCRIPTION = "Description is missing"
private const val RESULT_COLUMN = 3

private object AnnotatedWorkbookExporterComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<BulkUploaderLocalizedStrings>().toInstance(
                            mockk(relaxed = true) { every { getProducts(any()) } returns PRODUCTS_SHEET },
                        )
                        bind<BrandCatalogLocaleKeyProvider>().toInstance(
                            mockk { every { getDefaultLocaleKey(any()) } returns LocaleKey.ENGLISH },
                        )
                    }
                },
            ),
        )
        install(CatalogsBulkProductsEntitiesModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AnnotatedWorkbookExporterComponentTest {
    @MiskTestModule
    private val module = AnnotatedWorkbookExporterComponentTestModule

    @Inject
    private lateinit var exporter: AnnotatedWorkbookExporter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var dbBulkProductImportRunLogFactory: DbBulkProductImportRunLogFactory

    @Inject
    private lateinit var brandBulkProductsFileStore: BrandBulkProductsFileStore

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var annotatedWorkbookLabelsProvider: AnnotatedWorkbookLabelsProvider

    private val formatter = DataFormatter()
    private val everyRow = BulkProductImportRunAnnotatedFileRequest(rowNumbers = listOf(4, 5, 6, 7))
    private val createdToken = Token.generate<PRODUCT>()
    private val updatedToken = Token.generate<PRODUCT>()

    @Test
    fun `selecting every row exports each with its result and the created token`() {
        val run = seedCompletedRunWithUpload()

        val products = export(run)

        assertThat(products.column(RESULT_COLUMN)).containsExactly(
            labels().resultHeader,
            "",
            ImportResultColumnIdentifier.RESULT.value,
            label(ImportRowResult.CREATED),
            label(ImportRowResult.NOT_PROCESSED),
            label(ImportRowResult.NOT_IMPORTED),
            label(ImportRowResult.UPDATED),
        )
        assertThat(products.cellText(4, 0)).isEqualTo(createdToken.id)
        assertThat(products.cellText(6, RESULT_COLUMN + 1)).isEqualTo(MISSING_DESCRIPTION)
    }

    @Test
    fun `selected rows export whole products only`() {
        val run = seedCompletedRunWithUpload()

        val products = export(run, BulkProductImportRunAnnotatedFileRequest(rowNumbers = listOf(6)))

        assertThat(products.lastRowNum).isEqualTo(4)
        assertThat((4..5).map { products.cellText(it, 1) to products.cellText(it, RESULT_COLUMN) }).containsExactly(
            FAILED_NAME to label(ImportRowResult.NOT_PROCESSED),
            FAILED_NAME to label(ImportRowResult.NOT_IMPORTED),
        )
    }

    @Test
    fun `failedRowsOnly exports whole products of not-imported rows`() {
        val run = seedCompletedRunWithUpload()

        val products = export(run, BulkProductImportRunAnnotatedFileRequest(failedRowsOnly = true))

        assertThat(products.lastRowNum).isEqualTo(4)
        assertThat((4..5).map { products.cellText(it, 1) to products.cellText(it, RESULT_COLUMN) }).containsExactly(
            FAILED_NAME to label(ImportRowResult.NOT_PROCESSED),
            FAILED_NAME to label(ImportRowResult.NOT_IMPORTED),
        )
    }

    @Test
    fun `failedRowsOnly ignores explicit row numbers`() {
        val run = seedCompletedRunWithUpload()

        val products = export(
            run,
            BulkProductImportRunAnnotatedFileRequest(rowNumbers = listOf(4), failedRowsOnly = true),
        )

        assertThat(products.lastRowNum).isEqualTo(4)
        assertThat(products.cellText(4, 1)).isEqualTo(FAILED_NAME)
    }

    @Test
    fun `disabled toggle hides the annotated file`() {
        val run = seedCompletedRunWithUpload()
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)

        assertThatThrownBy { export(run) }.isNotFound()
    }

    @Test
    fun `run that is still running has no annotated file`() {
        val run = seedCompletedRunWithUpload(status = IN_PROGRESS)

        assertThatThrownBy { export(run) }.isNotFound()
    }

    @Test
    fun `run of another brand is not found`() {
        val run = seedCompletedRunWithUpload()
        val otherBrand = SeededRun(Token.generate(), run.token, run.id)

        assertThatThrownBy { export(otherBrand) }.isNotFound()
    }

    @Test
    fun `expired original upload is gone`() {
        val run = seedCompletedRunWithUpload(uploadOriginal = false)

        assertThatThrownBy { export(run) }.isGone()
    }

    @Test
    fun `run past the row limit is too large to download now`() {
        val run = seedCompletedRunWithUpload()
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS, 6)

        assertThat(exporter.export(run.brandToken, run.token, everyRow))
            .isEqualTo(AnnotatedFileExport.TooLarge)
    }

    @Test
    fun `original past the size limit is too large to download now`() {
        val run = seedCompletedRunWithUpload()
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES, 1L)

        assertThat(exporter.export(run.brandToken, run.token, everyRow))
            .isEqualTo(AnnotatedFileExport.TooLarge)
        exportMetric(Outcome.TOO_LARGE).hasCountOf(1)
        exportMetric(Outcome.FAILED).recordedNoMetrics()
    }

    @Test
    fun `download that throws is counted as a failed export`() {
        val run = seedCompletedRunWithUpload()
        amazonS3.throwOnGetObject(brandBulkProductsFileStore.getBucketName(), documentId(run.token))

        assertThatThrownBy { export(run) }.hasMessageContaining("Forced getObject failure")
        exportMetric(Outcome.FAILED).hasCountOf(1)
    }

    @Test
    fun `export without the size guard annotates a run past both limits`() {
        val run = seedCompletedRunWithUpload()
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_ROWS, 6)
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES, 1L)

        val annotated = exporter.exportWithoutSizeGuard(run.brandToken, run.token, everyRow)

        val products = XSSFWorkbook(annotated.inputStream()).getSheet(PRODUCTS_SHEET)
        assertThat(products.cellText(7, RESULT_COLUMN)).isEqualTo(label(ImportRowResult.UPDATED))
    }

    @Test
    fun `export without the size guard still needs an eligible run`() {
        val run = seedCompletedRunWithUpload(status = IN_PROGRESS)

        assertThatThrownBy {
            exporter.exportWithoutSizeGuard(run.brandToken, run.token, everyRow)
        }.isNotFound()
    }

    @Test
    fun `annotated file is available for a complete run whose original still exists`() {
        val run = seedCompletedRunWithUpload()

        assertThat(exporter.isAvailable(run.brandToken, wireRun(run, COMPLETE))).isTrue()
    }

    @Test
    fun `annotated file needs the toggle and a complete run and the original`() {
        val run = seedCompletedRunWithUpload()
        val expiredRun = seedCompletedRunWithUpload(uploadOriginal = false)

        assertThat(exporter.isAvailable(run.brandToken, wireRun(run, IN_PROGRESS))).isFalse()
        assertThat(exporter.isAvailable(expiredRun.brandToken, wireRun(expiredRun, COMPLETE))).isFalse()
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        assertThat(exporter.isAvailable(run.brandToken, wireRun(run, COMPLETE))).isFalse()
    }

    @Test
    fun `annotated file stays available when the original is past the size limit`() {
        val run = seedCompletedRunWithUpload()
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ANNOTATED_FILE_MAX_BYTES, 1L)

        assertThat(exporter.isAvailable(run.brandToken, wireRun(run, COMPLETE))).isTrue()
    }

    private data class SeededRun(
        val brandToken: Token<BRAND>,
        val token: Token<BULK_PRODUCT_IMPORT_RUN>,
        val id: Id<DbCatalogsBulkProductImportRun>,
    )

    private fun wireRun(run: SeededRun, status: ImportStatus): BulkProductImportRun {
        return BulkProductImportRun(token = run.token.id, documentId = documentId(run.token), status = status)
    }

    private fun exportMetric(outcome: Outcome): MetricAssert.CounterAssert<AnnotatedFileExportMetric, Long> =
        MetricAssert.assertThatMetric(AnnotatedFileExportMetric).withLabels(AnnotatedFileExportMetric.Labels.OUTCOME withValue outcome)

    private fun documentId(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): String = "2026/09/29/${runToken.id}/abcde"

    private fun export(
        run: SeededRun,
        request: BulkProductImportRunAnnotatedFileRequest = everyRow,
    ): Sheet {
        val annotated = exporter.export(run.brandToken, run.token, request) as AnnotatedFileExport.Generated
        return XSSFWorkbook(annotated.bytes.inputStream()).getSheet(PRODUCTS_SHEET)
    }

    private fun seedCompletedRunWithUpload(status: ImportStatus = COMPLETE, uploadOriginal: Boolean = true): SeededRun {
        val brandToken = Token.generate<BRAND>()
        val runToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val documentId = documentId(runToken)
        val runId = transactor.callPrimary { session ->
            val dbRun = dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                brandToken = brandToken,
                documentId = documentId,
                userToken = Token.generate<USER>(),
                type = BULK_UPLOADER,
                batchOperationToken = Token.generate(),
                mode = COMMIT,
            )
            dbRun.status = status
            dbBulkProductImportRunLogFactory.createRowSuccessLog(session, dbRun.token, 4, CREATED_NAME, createdToken.id, ENTITY_CREATED)
            dbBulkProductImportRunLogFactory.createRowErrorLog(
                session = session,
                bulkProductImportRunToken = dbRun.token,
                rowNumber = 6,
                rowKey = FAILED_NAME,
                error = BulkImportError(localizedMessage = MISSING_DESCRIPTION, englishMessage = MISSING_DESCRIPTION),
            )
            dbBulkProductImportRunLogFactory.createRowSuccessLog(session, dbRun.token, 7, UPDATED_NAME, updatedToken.id, ENTITY_UPDATED)
            dbRun.id
        }
        if (uploadOriginal) {
            brandBulkProductsFileStore.saveToS3(documentId, uploadedFile().inputStream())
        }
        return SeededRun(brandToken, runToken, runId)
    }

    private fun uploadedFile(): ByteArray {
        val identifiers = listOf(PRODUCT_TOKEN, PRODUCT_NAME, PRODUCT_DESCRIPTION)
        return XSSFWorkbook().use { workbook ->
            workbook.createSheet(PRODUCTS_SHEET).apply {
                writeRow(0, identifiers.map { it.name })
                writeRow(1, identifiers.map { "Mandatory" })
                writeRow(2, identifiers.map { it.value })
                writeRow(3, listOf("", CREATED_NAME, "A mug"))
                writeRow(4, listOf("", FAILED_NAME, "A mug"))
                writeRow(5, listOf("", FAILED_NAME, ""))
                writeRow(6, listOf(updatedToken.id, UPDATED_NAME, "A mug"))
            }
            val output = ByteArrayOutputStream()
            workbook.write(output)
            output.toByteArray()
        }
    }

    private fun labels(): AnnotatedWorkbookLabels = annotatedWorkbookLabelsProvider.get(LocaleKey.ENGLISH)

    private fun label(result: ImportRowResult): String = labels().rowResults.getValue(result)

    private fun Sheet.writeRow(rowIndex: Int, values: List<String>) {
        val row = createRow(rowIndex)
        for ((columnIndex, value) in values.withIndex()) { row.createCell(columnIndex).setCellValue(value) }
    }

    private fun Sheet.column(columnIndex: Int): List<String> = (0..lastRowNum).map { cellText(it + 1, columnIndex) }

    private fun Sheet.cellText(rowNumber: Int, columnIndex: Int): String {
        return formatter.formatCellValue(getRow(rowNumber - 1)?.getCell(columnIndex))
    }
}

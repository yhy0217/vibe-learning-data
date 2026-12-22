package com.faire.catalogs.bulk_products.file_stores

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.catalogs.bulk_products.file_stores.service.ProductSheetStore
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.images.PhotoAssignmentAudit
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.UnvalidatedRowChunk
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.localization.LocaleKey
import com.faire.persistence.FakeMysqlModule
import com.faire.test.FaireTestRule
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val BASE_IMPORT_DOCUMENT_ID = "2016/01/01/bipr_fake/rand"
private val BATCH_OPERATION_TOKEN = "bat_fake".toToken<BATCH_OPERATION>()

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductSheetStoreComponentTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestAmazonS3Module,
            FakeMysqlModule,
            // BulkUploaderLocalizedStrings' sheet name is not exercised by any assertion here, so its
            // own collaborators (taxonomy loader, action-scoped locale/currency, price constraints)
            // are stubbed instead of resolved for real — they are orthogonal to ProductSheetStore's
            // CSV round-trip behavior under test.
            object : KAbstractModule() {
                override fun configure() {}

                @Provides
                @Singleton
                fun provideBulkUploaderLocalizedStrings(): BulkUploaderLocalizedStrings {
                    val brandCatalogLocaleKeyProvider = mockk<BrandCatalogLocaleKeyProvider>()
                    every {
                        brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession()
                    } returns LocaleKey.ENGLISH

                    return BulkUploaderLocalizedStrings(
                        stringTranslator = mockk(relaxed = true),
                        sheetNames = mockk(relaxed = true),
                        productVariationOptionNamesProvider = mockk(relaxed = true),
                        moneyFormatter = mockk(relaxed = true),
                        currentUserEntityProvider = mockk(relaxed = true),
                        productOptionPriceConstraints = mockk(relaxed = true),
                        productVariationHelper = mockk(relaxed = true),
                        brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
                        settings = mockk(relaxed = true),
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var brandBulkProductsFileStore: BrandBulkProductsFileStore

    @Inject
    private lateinit var productSheetStore: ProductSheetStore

    @Test
    fun `document id`() {
        val baseImportDocumentId = brandBulkProductsFileStore.getDocumentId("bipr_fake".toToken())
        assertThat(productSheetStore.getDocumentId(baseImportDocumentId))
            .isEqualTo("2016/01/01/bipr_fake/csv")
        assertThat(productSheetStore.getFileValidatedDocumentId(baseImportDocumentId))
            .isEqualTo("2016/01/01/bipr_fake/file-validated-csv")
    }

    @Test
    fun `assignment audit document id`() {
        assertThat(productSheetStore.getAssignmentAuditDocumentId(BASE_IMPORT_DOCUMENT_ID, BATCH_OPERATION_TOKEN))
            .isEqualTo("2016/01/01/bipr_fake/image-assignments-bat_fake")
    }

    @Test
    fun `save and read assignment audit`() {
        val audit = PhotoAssignmentAudit(
            assignedImagesByRowNumber = mapOf(
                4 to listOf(
                    AssignedImage(
                        key = "batman-cape.jpg",
                        rowNumber = 4,
                        slot = AssignedImage.PRODUCT_SLOT,
                        matcherName = AssignedImage.PRODUCT_NAME_MATCHER_NAME,
                        stayDraft = false,
                    ),
                ),
                6 to listOf(
                    AssignedImage(
                        key = "rc-01.jpg",
                        rowNumber = 6,
                        slot = AssignedImage.PRODUCT_SLOT,
                        matcherName = "SKU",
                        stayDraft = true,
                    ),
                ),
            ),
            unassignedImages = listOf(
                PhotoAssignmentAudit.UnassignedImage(key = "cape.jpg", reason = "AMBIGUOUS", candidateCount = 2),
            ),
        )

        productSheetStore.saveAssignmentAudit(audit, BASE_IMPORT_DOCUMENT_ID, BATCH_OPERATION_TOKEN)

        assertThat(productSheetStore.getAssignmentAudit(BASE_IMPORT_DOCUMENT_ID, BATCH_OPERATION_TOKEN))
            .isEqualTo(audit)
    }

    @Test
    fun `missing assignment audit reads as null`() {
        assertThat(productSheetStore.getAssignmentAudit(BASE_IMPORT_DOCUMENT_ID, BATCH_OPERATION_TOKEN)).isNull()
    }

    @Test
    fun `assignment audit written by another version reads without its unknown and absent properties`() {
        s3Client.put(
            bucketName = productSheetStore.getBucketName(),
            fileName = productSheetStore.getAssignmentAuditDocumentId(BASE_IMPORT_DOCUMENT_ID, BATCH_OPERATION_TOKEN),
            content = """
                {
                  "unassigned_images": [
                    {"key": "cape.jpg", "reason": "A_NEWER_REASON", "candidate_count": 0, "a_newer_property": true}
                  ],
                  "a_newer_summary": {"assigned": 0}
                }
            """.trimIndent(),
        )

        assertThat(productSheetStore.getAssignmentAudit(BASE_IMPORT_DOCUMENT_ID, BATCH_OPERATION_TOKEN)).isEqualTo(
            PhotoAssignmentAudit(
                assignedImagesByRowNumber = mapOf(),
                unassignedImages = listOf(
                    PhotoAssignmentAudit.UnassignedImage(
                        key = "cape.jpg",
                        reason = "A_NEWER_REASON",
                        candidateCount = 0,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `save and read file validated sheet`() {
        val sheet = UnvalidatedSheet(
            name = "Products",
            rows = productSheetHeaders() + productRowChunk(4, "Batman Cape").rows,
        )
        val baseImportDocumentId = "2016/01/01/bipr_fake/rand"

        assertThat(productSheetStore.getFileValidatedSheet(baseImportDocumentId, sheet.name)).isNull()

        productSheetStore.saveFileValidatedSheet(sheet, baseImportDocumentId)

        val retrievedSheet = productSheetStore.getFileValidatedSheet(baseImportDocumentId, sheet.name)!!
        assertThat(retrievedSheet.name).isEqualTo(sheet.name)
        assertThat(retrievedSheet.rows.map { it.rowNumber }).containsExactlyElementsOf(sheet.rows.map { it.rowNumber })

        for ((expectedRow, row) in sheet.rows.zip(retrievedSheet.rows)) {
            assertThat(row.rowNumber).isEqualTo(expectedRow.rowNumber)
            assertThat(row.cells).hasSize(expectedRow.cells.size)
            for ((expectedCell, cell) in expectedRow.cells.zip(row.cells)) {
                assertThat(cell.columnIndex).isEqualTo(expectedCell.columnIndex)
                assertThat(cell.value).isEqualTo(expectedCell.value)
            }
        }
    }

    @Test
    fun `save and read product rows`() {
        val headers = productSheetHeaders()
        val unvalidatedChunks = listOf(
            productRowChunk(startingRowNumber = 4, productName = "Batman Cape"),
            productRowChunk(startingRowNumber = 6, productName = "Random Cape"),
        )
        val baseImportDocumentId = "2016/01/01/bipr_fake/rand"

        val byteRanges = productSheetStore.saveChunksToS3(unvalidatedChunks, headers, baseImportDocumentId)
        val documentId = productSheetStore.getDocumentId(baseImportDocumentId)

        val csv = s3Client.getInputStream(productSheetStore.getBucketName(), documentId)
            ?.use { it.bufferedReader().readText() }
        assertThat(csv).isEqualTo(
            """
          "1","Product Name","Product Token","Product Type","Option 1 Name","Option 1 Value"
          "2"
          "3","info_product_name","info_product_token","info_product_type","option_1_name","option_1_value"
          "4","Batman Cape","","Cape","Color","Red"
          "5","Batman Cape","","Cape","Color","Black"
          "1","Product Name","Product Token","Product Type","Option 1 Name","Option 1 Value"
          "2"
          "3","info_product_name","info_product_token","info_product_type","option_1_name","option_1_value"
          "6","Random Cape","","Cape","Color","Red"
          "7","Random Cape","","Cape","Color","Black"
          
            """.trimIndent(),
        )

        for ((byteRange, unvalidatedChunk) in byteRanges.zip(unvalidatedChunks)) {
            val productRows = unvalidatedChunk.rows
            val s3ProductSheet = productSheetStore.getProductSheet(documentId, byteRange)!!
            assertThat(s3ProductSheet.rows).hasSize(headers.size + productRows.size)

            for ((expectedRow, row) in (headers + productRows).zip(s3ProductSheet.rows)) {
                assertThat(row.cells).hasSize(expectedRow.cells.size)
                for ((expectedCell, cell) in expectedRow.cells.zip(row.cells)) {
                    assertThat(cell.columnIndex).isEqualTo(expectedCell.columnIndex)
                    assertThat(cell.type::class.simpleName).isEqualTo(expectedCell.type::class.simpleName)
                    assertThat(cell.value).isEqualTo(expectedCell.value)
                }
            }
        }
    }

    private fun productSheetHeaders(): List<UnvalidatedRow> {
        return listOf(
            UnvalidatedRow(
                rowNumber = 1,
                cells = listOf("Product Name", "Product Token", "Product Type", "Option 1 Name", "Option 1 Value")
                    .mapIndexed { index, name -> UnvalidatedCell(index, CellType.String, name) },
            ),
            UnvalidatedRow(rowNumber = 2, cells = listOf()),
            UnvalidatedRow(
                rowNumber = 3,
                cells = listOf(
                    "info_product_name",
                    "info_product_token",
                    "info_product_type",
                    "option_1_name",
                    "option_1_value",
                ).mapIndexed { index, identifier -> UnvalidatedCell(index, CellType.String, identifier) },
            ),
        )
    }

    private fun productRowChunk(startingRowNumber: Int, productName: String): UnvalidatedRowChunk {
        val rows = listOf("Red", "Black").mapIndexed { index, color ->
            UnvalidatedRow(
                rowNumber = startingRowNumber + index,
                cells = listOf(
                    UnvalidatedCell(0, CellType.String, productName),
                    UnvalidatedCell(1, CellType.String, ""),
                    UnvalidatedCell(2, CellType.String, "Cape"),
                    UnvalidatedCell(3, CellType.String, "Color"),
                    UnvalidatedCell(4, CellType.String, color),
                ),
            )
        }
        return UnvalidatedRowChunk(key = productName.lowercase(), keyDisplayName = productName, rows = rows)
    }
}

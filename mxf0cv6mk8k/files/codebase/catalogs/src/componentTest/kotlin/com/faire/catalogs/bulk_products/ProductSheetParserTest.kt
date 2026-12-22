package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEST_SELLER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STYLE_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.PRODUCT_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.NUM_HEADERS
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductSheetParser
import com.faire.catalogs.bulk_products.service.RowChunk
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.catalogs.bulk_products.service.key
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.StringTranslator
import com.faire.persistence.WriteSession
import com.faire.product.ProductOptionDatabaseConstraints.BRAND_CODE_MAX_LENGTH
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.FaireMoney
import com.faire.test.FaireTestRule
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val INVALID_OPTION_STATUS = "Not a status"
private const val INVALID_CHECK_DIGIT_GTIN = "012345678904"
private const val INVALID_TARIFF_CODE = "12345"
private const val UNREADABLE_PRICE = "9.90 GBP"
private const val INVALID_TESTER_PRICE = "abc"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductSheetParserTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<ColumnSetGeneratorProvider>().toInstance(BulkImportSheetTestSupport.columnSetGeneratorProvider())
                    bind<KeyColumnProvider>().toInstance(BulkImportSheetTestSupport.keyColumnProvider())
                    bind<StringTranslator>().toInstance(FakeEnglishStringTranslator())
                }
            },
        )
        .build()

    @Inject
    private lateinit var productSheetParser: ProductSheetParser

    @Inject
    private lateinit var columnSetGeneratorProvider: ColumnSetGeneratorProvider

    @Test
    fun `collects every bad row in one pass`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(
            listOf(
                goodBulkUploaderRow(),
                badBulkUploaderRow("Bad One"),
                badBulkUploaderRow("Bad Two"),
                badBulkUploaderRow("Bad Three"),
            ),
        )

        val result = parse(sheet, logger)

        assertThat(result.errorRowNumbers).containsExactly(5, 6, 7)
        assertThat(result.sheet.errorRowCount).isEqualTo(3)
        assertThat(result.sheet.rows.map { it.rowNumber }).containsExactly(4)
        assertThat(logger.rowColumnErrors.map { it.rowNumber }).containsExactly(5, 6, 7)
    }

    @Test
    fun `clean sheet has zero error rows`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow()))

        val result = parse(sheet, logger)

        assertThat(result.errorRowNumbers).isEmpty()
        assertThat(result.sheet.errorRowCount).isEqualTo(0)
        assertThat(result.sheet.rows).hasSize(1)
        assertThat(logger.rowColumnErrors).isEmpty()
    }

    @Test
    fun `drops an invalid optional cell and keeps the row when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (OPTION_STATUS to INVALID_OPTION_STATUS)))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).isEmpty()
        assertThat(logger.rowColumnErrors).isEmpty()
        val decorated = result.sheet.rows.single().cells
            .fold(ProductOrOptionData()) { data, cell -> cell.decorate(data) }
        with(decorated.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(OPTION_STATUS)
            assertThat(value).isEqualTo(INVALID_OPTION_STATUS)
        }
        assertThat(decorated.optionStatus).isNull()
    }

    @Test
    fun `fails the row for an invalid optional cell when dropping is disabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (OPTION_STATUS to INVALID_OPTION_STATUS)))

        val result = parse(sheet, logger)

        assertThat(result.errorRowNumbers).containsExactly(4)
        with(logger.rowColumnErrors.single().columnErrors.single()) {
            assertThat(columnIdentifier).isEqualTo(OPTION_STATUS.toString())
            assertThat(error.key).isEqualTo("xlsx_bulk_uploader.error.valid_data_option")
            assertThat(error.englishMessage).isEqualTo(
                "“$INVALID_OPTION_STATUS” isn’t one of the options for translated. " +
                    "Choose a value from the dropdown, or copy one from the translated tab.",
            )
        }
    }

    @Test
    fun `drops a too-long sku and keeps the row when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val longSku = "a".repeat(BRAND_CODE_MAX_LENGTH + 1)
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (SKU to longSku)))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).isEmpty()
        val decorated = decorate(result)
        with(decorated.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(SKU)
            assertThat(value).isEqualTo(longSku)
        }
        assertThat(decorated.sku).isNull()
    }

    @Test
    fun `drops an invalid gtin and keeps the row when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (GTIN to INVALID_CHECK_DIGIT_GTIN)))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).isEmpty()
        val decorated = decorate(result)
        with(decorated.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(GTIN)
            assertThat(value).isEqualTo(INVALID_CHECK_DIGIT_GTIN)
        }
        assertThat(decorated.gtinCode).isNull()
    }

    @Test
    fun `drops an invalid tariff code and keeps the row when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (TARIFF_CODE to INVALID_TARIFF_CODE)))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).isEmpty()
        val decorated = decorate(result)
        with(decorated.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(TARIFF_CODE)
            assertThat(value).isEqualTo(INVALID_TARIFF_CODE)
        }
        assertThat(decorated.tariffCode).isNull()
    }

    @Test
    fun `fails the row for an invalid gtin when dropping is disabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (GTIN to INVALID_CHECK_DIGIT_GTIN)))

        val result = parse(sheet, logger)

        assertThat(result.errorRowNumbers).containsExactly(4)
        assertThat(logger.rowColumnErrors.single().columnErrors.single().columnIdentifier)
            .isEqualTo(GTIN.toString())
    }

    @Test
    fun `drops an unreadable price and keeps the row when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (USD_PRICE_WHOLESALE to UNREADABLE_PRICE)))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).isEmpty()
        val decorated = decorate(result)
        with(decorated.invalidOptionalCells.single()) {
            assertThat(columnIdentifier).isEqualTo(USD_PRICE_WHOLESALE)
            assertThat(value).isEqualTo(UNREADABLE_PRICE)
        }
        assertThat(decorated.wholesalePrice).isNull()
    }

    @Test
    fun `drops invalid tester prices in every currency and preserves other cells`() {
        val logger = RecordingImportLogger()
        val testerPriceColumns = ProductColumnIdentifier.entries.filter { it.name.endsWith("_TESTER_PRICE") }
        val validRow = goodBulkUploaderRow()
        val sheet = buildProductSheet(listOf(validRow + testerPriceColumns.associateWith { INVALID_TESTER_PRICE }))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).isEmpty()
        assertThat(logger.rowColumnErrors).isEmpty()
        val decorated = decorate(result)
        assertThat(decorated.invalidOptionalCells.map { it.columnIdentifier })
            .containsExactlyInAnyOrderElementsOf(testerPriceColumns)
        assertThat(decorated.invalidOptionalCells).allSatisfy { assertThat(it.value).isEqualTo(INVALID_TESTER_PRICE) }
        assertThat(decorated.copy(invalidOptionalCells = listOf()))
            .isEqualTo(decorate(parse(buildProductSheet(listOf(validRow)), RecordingImportLogger())))
    }

    @Test
    fun `does not overwrite an existing tester price when decorating an edit row`() {
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (USD_TESTER_PRICE to INVALID_TESTER_PRICE)))
        val price = FaireMoney(amountCents = 500L, currency = "USD")

        val result = parse(sheet, RecordingImportLogger(), dropInvalidOptionalCells = true)
        val decorated = result.sheet.rows.single().cells
            .fold(ProductOrOptionData(testerPrice = price)) { data, cell -> cell.decorate(data) }

        assertThat(decorated.testerPrice).isEqualTo(price)
    }

    @Test
    fun `fails the row for an invalid tester price when dropping is disabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (USD_TESTER_PRICE to INVALID_TESTER_PRICE)))

        val result = parse(sheet, logger)

        assertThat(result.errorRowNumbers).containsExactly(4)
        assertThat(logger.rowColumnErrors.single().columnErrors.single().columnIdentifier)
            .isEqualTo(USD_TESTER_PRICE.toString())
    }

    @Test
    fun `still fails the row for a column that is not droppable when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(badBulkUploaderRow("Bad One")))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).containsExactly(4)
        assertThat(result.sheet.rows).isEmpty()
    }

    @Test
    fun `reads the faire managed on hand column as read-only when importing`() {
        val columnDefinitions = columnSetGeneratorProvider.get(BULK_UPLOADER).generateForImporting(
            listOf(FAIRE_MANAGED_ON_HAND.value),
        )

        assertThat(columnDefinitions.single().isReadOnly).isTrue()
    }

    @Test
    fun `reads the style code column as read-only when importing`() {
        val columnDefinitions = columnSetGeneratorProvider.get(BULK_UPLOADER).generateForImporting(
            listOf(STYLE_CODE.value),
        )

        assertThat(columnDefinitions.single().isReadOnly).isTrue()
    }

    @Test
    fun `parses a row with a style code into the same product as the row without it`() {
        val withoutStyleCode = parse(buildProductSheet(listOf(goodBulkUploaderRow())), RecordingImportLogger())
        val withStyleCodeLogger = RecordingImportLogger()
        val withStyleCode = parse(
            buildProductSheet(listOf(goodBulkUploaderRow() + (STYLE_CODE to "ST-1042"))),
            withStyleCodeLogger,
        )

        assertThat(withStyleCode.errorRowNumbers).isEmpty()
        assertThat(withStyleCodeLogger.rowColumnErrors).isEmpty()
        assertThat(decorate(withStyleCode)).isEqualTo(decorate(withoutStyleCode))
    }

    @Test
    fun `drops invalid dates yes-no inventory and tax cells when dropping is enabled`() {
        val cases = listOf(
            RESTOCK_DATE to "not-a-date",
            ORDER_BY_DATE to "not-a-date",
            SHIP_BY_END_DATE to "not-a-date",
            BEST_SELLER to "maybe",
            CONTINUE_SELLING_OUT_OF_STOCK to "maybe",
            KEEP_ACTIVE_PAST_ORDER_BY_DATE to "maybe",
            ON_HAND_INVENTORY to "ten",
            REDUCED_TAX_RATE to "not-a-rate",
        )

        for ((identifier, value) in cases) {
            val logger = RecordingImportLogger()
            val result = parse(
                buildProductSheet(listOf(goodBulkUploaderRow() + (identifier to value))),
                logger,
                dropInvalidOptionalCells = true,
            )

            assertThat(result.errorRowNumbers).describedAs(identifier.toString()).isEmpty()
            assertThat(logger.rowColumnErrors).describedAs(identifier.toString()).isEmpty()
            val decorated = result.sheet.rows.single().cells
                .fold(ProductOrOptionData()) { data, cell -> cell.decorate(data) }
            with(decorated.invalidOptionalCells.single()) {
                assertThat(columnIdentifier).describedAs(identifier.toString()).isEqualTo(identifier)
                assertThat(value).describedAs(identifier.toString()).isEqualTo(value)
            }
        }
    }

    @Test
    fun `still fails an invalid ship-by start date when dropping is enabled`() {
        val logger = RecordingImportLogger()
        val sheet = buildProductSheet(listOf(goodBulkUploaderRow() + (SHIP_BY_START_DATE to "not-a-date")))

        val result = parse(sheet, logger, dropInvalidOptionalCells = true)

        assertThat(result.errorRowNumbers).containsExactly(4)
        assertThat(logger.rowColumnErrors.single().columnErrors.single().columnIdentifier)
            .isEqualTo(SHIP_BY_START_DATE.toString())
    }

    private fun parse(
        sheet: UnvalidatedSheet,
        logger: RecordingImportLogger,
        dropInvalidOptionalCells: Boolean = false,
    ): SheetParser.ParsedSheet<ProductOrOptionData> {
        return productSheetParser.validateAndParse(
            importType = BULK_UPLOADER,
            productSheet = sheet,
            identifierRow = identifierRow(sheet),
            logger = logger,
            dropInvalidOptionalCells = dropInvalidOptionalCells,
        )
    }

    private fun decorate(result: SheetParser.ParsedSheet<ProductOrOptionData>): ProductOrOptionData {
        return result.sheet.rows.single().cells
            .fold(ProductOrOptionData()) { data, cell -> cell.decorate(data) }
    }

    private fun goodBulkUploaderRow(): Map<ProductColumnIdentifier, Any> {
        return mapOf(
            STATUS_V2 to "DRAFT",
            PRODUCT_NAME to "Valid Product",
            PRODUCT_TYPE to "Blanket",
            MINIMUM_ORDER_QUANTITY to "12",
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )
    }

    private fun badBulkUploaderRow(prefix: String): Map<ProductColumnIdentifier, Any> {
        return goodBulkUploaderRow().toMutableMap().apply {
            this[PRODUCT_NAME] = prefix + "x".repeat(PRODUCT_NAME_MAX_LENGTH)
        }
    }

    private fun identifierRow(sheet: UnvalidatedSheet): UnvalidatedRow {
        return sheet.rows.single { it.rowNumber == IDENTIFIER_ROW_INDEX + 1 }
    }

    private fun buildProductSheet(productSheetValues: List<Map<ProductColumnIdentifier, Any>>): UnvalidatedSheet {
        val allRowIdentifiers = productSheetValues.flatMap { it.keys }.distinct()
        val columnDefinitions = columnSetGeneratorProvider.get(BULK_UPLOADER)
            .generateForImporting(allRowIdentifiers.map { it.value })

        val headerRows = (1 until NUM_HEADERS).map { rowNumber ->
            UnvalidatedRow(rowNumber = rowNumber, cells = listOf())
        }
        val identifierRow = UnvalidatedRow(
            rowNumber = IDENTIFIER_ROW_INDEX + 1,
            cells = columnDefinitions.mapIndexed { index, columnDefinition ->
                UnvalidatedCell(
                    columnIndex = index,
                    type = CellType.String,
                    value = columnDefinition.identifier.value,
                )
            },
        )
        val productRows = productSheetValues.mapIndexed { index, productRowValues ->
            UnvalidatedRow(
                rowNumber = index + NUM_HEADERS + 1,
                cells = columnDefinitions.mapIndexed { cellIndex, columnDefinition ->
                    UnvalidatedCell(
                        columnIndex = cellIndex,
                        type = CellType.String,
                        value = productRowValues[columnDefinition.identifier]?.toString() ?: "",
                    )
                },
            )
        }

        return UnvalidatedSheet(
            name = "Products",
            rows = headerRows + identifierRow + productRows,
        )
    }

    private class RecordingImportLogger : ImportLogger {
        val rowColumnErrors = mutableListOf<RowColumnError>()

        data class RowColumnError(
            val rowNumber: Int,
            val rowKey: String?,
            val columnErrors: List<SheetParser.ColumnError>,
        )

        override fun logChunkErrors(chunkMetadata: ChunkMetadata, error: BulkImportError) = Unit

        override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, error: BulkImportError) = Unit

        override fun logRowErrors(productOrOptionDataRows: List<ProductOrOptionDataRow>, throwable: Throwable) = Unit

        override fun logRowError(
            row: ProductOrOptionDataRow,
            error: BulkImportError,
            productToken: Token<PRODUCT>?,
        ) = Unit

        override fun logRowColumnErrors(
            rowNumber: Int,
            rowKey: String?,
            columnErrors: List<SheetParser.ColumnError>,
        ) {
            rowColumnErrors += RowColumnError(rowNumber, rowKey, columnErrors)
        }

        override fun logRowChunkError(rowChunk: RowChunk<*, *>, error: BulkImportError) = Unit

        override fun logRowWarning(row: ProductOrOptionDataRow, warning: BulkImportError) = Unit

        override fun logDryRunRowNotes(productOrOptionDataRows: List<ProductOrOptionDataRow>) = Unit

        override fun logProductUnchanged(session: WriteSession, row: ProductOrOptionDataRow, productToken: Token<PRODUCT>) =
            Unit

        override fun logProductCreated(
            session: WriteSession,
            row: ProductOrOptionDataRow,
            productToken: Token<PRODUCT>,
            isDraft: Boolean,
            draftOrigin: BulkProductImportRunLog.DraftOrigin?,
        ) = Unit

        override fun logProductUpdated(session: WriteSession, row: ProductOrOptionDataRow, productToken: Token<PRODUCT>) =
            Unit

        override fun logProductDeleted(session: WriteSession, row: ProductOrOptionDataRow, productToken: Token<PRODUCT>) =
            Unit

        override fun logRowSuccess(
            session: WriteSession,
            row: ProductOrOptionDataRow,
            productToken: Token<PRODUCT>,
            action: BulkProductImportRunLog.EntityAction,
            draftOrigin: BulkProductImportRunLog.DraftOrigin?,
        ) = Unit

        override fun logFileError(error: BulkImportError) = Unit

        override fun logRowQualityIssue(row: ProductOrOptionDataRow, productToken: Token<PRODUCT>, message: String) =
            Unit
    }
}

package com.faire.catalogs.bulk_products

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.internalServiceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride.SheetArg
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.SharedErrorSheetArgsResolver
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.catalogs.bulk_products.service.toIssues
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ApiError
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_UNMAPPED
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_VALIDATION
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_TOO_LONG
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_MISSING_PRICES
import com.faire.proto.data.BulkProductImportIssue.Code.FILE_NO_VALID_ROWS
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_EXISTS
import com.faire.proto.data.BulkProductImportIssue.Code.NOTE_INVENTORY_STALE
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Matte Leggings"
private const val NOTE_MESSAGE = "Saved as Draft: missing prices"
private const val NOTE_KEY = "xlsx_bulk_uploader.warning.saved_as_draft_missing_prices"
private const val ERROR_MESSAGE = "Product with name already exists"
private const val ERROR_KEY = "xlsx_bulk_uploader.error.product_name_exists"
private const val OTHER_NOTE_MESSAGE = "Inventory was changed"
private const val API_MESSAGE = "Cannot delete product"
private const val UNEXPECTED_CATALOGS_ERROR_KEY = "xlsx_bulk_uploader.error.unexpected_catalogs_error"
private const val UNEXPECTED_CATALOGS_ERROR = "We couldn’t save this product because of an unexpected problem."
private const val TARIFF_CODE = "999999"
private const val TARIFF_CODE_UPDATE_SERVICE_ERROR_CODE =
    "ProductTariffInformationUpdaterServiceException.HS6_TARIFF_CODE_UPDATE_EXCEPTION"
private const val INVALID_TARIFF_CODE_ERROR =
    "Tariff code 999999 isn’t a valid HS6 code. Check it and fix it in HS6 Tariff Code, or leave the cell blank."
private const val COLUMN_IDENTIFIER = "product_name"
private const val SELLING_METHOD_COLUMN_IDENTIFIER = "SELLING_METHOD"
private const val DESCRIPTION_COLUMN_IDENTIFIER = "PRODUCT_DESCRIPTION"
private const val LOG_LIMIT = 100

private val NOTE = BulkImportError(
    englishMessage = "",
    localizedMessage = NOTE_MESSAGE,
    code = DRAFT_MISSING_PRICES,
)
private val OTHER_NOTE = BulkImportError(
    englishMessage = "",
    localizedMessage = OTHER_NOTE_MESSAGE,
    code = NOTE_INVENTORY_STALE,
)
private val ERROR = BulkImportError(englishMessage = "", localizedMessage = "", code = ID_NAME_EXISTS)

private object SheetLoggerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class SheetLoggerTest {
    @MiskTestModule
    private val module = SheetLoggerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var importRunLogFactory: DbBulkProductImportRunLogFactory

    private val stringTranslator: StringTranslator = mockk(relaxed = true)

    private val firstRow = ProductOrOptionDataRow(
        rowNumber = 2,
        productOrOptionData = ProductOrOptionData(name = PRODUCT_NAME),
        rowGroupHasErrors = false,
    )
    private val secondRow = firstRow.copy(rowNumber = 3)

    @Test
    fun `buffered notes are written with the success line of their row`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = true)

        sheetLogger.logRowWarning(firstRow, NOTE)
        sheetLogger.logRowWarning(firstRow, OTHER_NOTE)

        assertThat(findLogs(runToken)).isEmpty()

        logProductsCreated(sheetLogger, listOf(firstRow, secondRow))

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(firstRow.rowNumber, ROW_WARNING, NOTE_MESSAGE, DRAFT_MISSING_PRICES),
            LogLine(firstRow.rowNumber, ROW_WARNING, OTHER_NOTE_MESSAGE, NOTE_INVENTORY_STALE),
            LogLine(firstRow.rowNumber, ROW_SUCCESS, null, null),
            LogLine(secondRow.rowNumber, ROW_SUCCESS, null, null),
        )
    }

    @Test
    fun `buffered notes survive a rolled-back success transaction`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = true)
        sheetLogger.logRowWarning(firstRow, NOTE)

        assertThatThrownBy {
            transactor.callPrimary { session ->
                sheetLogger.logProductCreated(session, firstRow, Token.generate(), isDraft = true)
                error("rolled back")
            }
        }.hasMessage("rolled back")
        logProductsCreated(sheetLogger, listOf(firstRow))

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(firstRow.rowNumber, ROW_WARNING, NOTE_MESSAGE, DRAFT_MISSING_PRICES),
            LogLine(firstRow.rowNumber, ROW_SUCCESS, null, null),
        )
    }

    @Test
    fun `buffered notes are dropped when the group ends in an error`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = true)

        sheetLogger.logRowWarning(firstRow, NOTE)
        sheetLogger.logRowErrors(listOf(firstRow, secondRow), ERROR)

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(firstRow.rowNumber, ERROR_INVALID_ROW, "", ID_NAME_EXISTS),
            LogLine(secondRow.rowNumber, ERROR_INVALID_ROW, "", ID_NAME_EXISTS),
        )
    }

    @Test
    fun `buffered notes are not written when the group has no outcome line`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = true)

        sheetLogger.logRowWarning(firstRow, NOTE)

        assertThat(findLogs(runToken)).isEmpty()
    }

    @Test
    fun `unbuffered notes are written immediately`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = false)

        sheetLogger.logRowWarning(firstRow, NOTE)
        sheetLogger.logRowErrors(listOf(firstRow, secondRow), ERROR)

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(firstRow.rowNumber, ROW_WARNING, NOTE_MESSAGE, DRAFT_MISSING_PRICES),
            LogLine(firstRow.rowNumber, ERROR_INVALID_ROW, "", ID_NAME_EXISTS),
            LogLine(secondRow.rowNumber, ERROR_INVALID_ROW, "", ID_NAME_EXISTS),
        )
    }

    @Test
    fun `buffered notes are written when a dry-run group would be saved`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = true)

        sheetLogger.logRowWarning(firstRow, NOTE)
        sheetLogger.logRowWarning(secondRow, OTHER_NOTE)
        sheetLogger.logDryRunRowNotes(listOf(firstRow, secondRow))
        sheetLogger.logDryRunRowNotes(listOf(firstRow, secondRow))

        assertThat(findLogs(runToken)).containsExactlyInAnyOrder(
            LogLine(firstRow.rowNumber, ROW_WARNING, NOTE_MESSAGE, DRAFT_MISSING_PRICES),
            LogLine(secondRow.rowNumber, ROW_WARNING, OTHER_NOTE_MESSAGE, NOTE_INVENTORY_STALE),
        )
    }

    @Test
    fun `buffered notes are not written for a dry-run group that logged an error`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = true)

        sheetLogger.logRowColumnErrors(
            rowNumber = secondRow.rowNumber,
            rowKey = PRODUCT_NAME,
            columnErrors = listOf(
                SheetParser.ColumnError(
                    error = ERROR,
                    columnIdentifier = COLUMN_IDENTIFIER,
                ),
            ),
        )
        sheetLogger.logRowWarning(firstRow, NOTE)
        sheetLogger.logDryRunRowNotes(listOf(firstRow))

        assertThat(findLogs(runToken)).containsExactly(LogLine(secondRow.rowNumber, ERROR_INVALID_ROW, "", ID_NAME_EXISTS))
    }

    @Test
    fun `unbuffered notes are not written again for a dry-run group`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = false)

        sheetLogger.logRowWarning(firstRow, NOTE)
        sheetLogger.logDryRunRowNotes(listOf(firstRow))

        assertThat(findLogs(runToken)).containsExactly(LogLine(firstRow.rowNumber, ROW_WARNING, NOTE_MESSAGE, DRAFT_MISSING_PRICES))
    }

    @Test
    fun `warning keeps the same status message and stores the code of its key`() {
        every { stringTranslator.get(NOTE_KEY) } returns NOTE_MESSAGE
        val runToken = seedImportRun()

        sheetLogger(runToken, bufferRowNotes = false).logRowWarning(firstRow, stringTranslator.getWarning(NOTE_KEY))

        transactor.callReplicaReadOnly { session ->
            with(findDbLogs(session, runToken).single()) {
                assertThat(status).isEqualTo(ROW_WARNING)
                assertThat(statusMessage).isEqualTo(stringTranslator.get(NOTE_KEY))
                assertThat(englishStatusMessage).isNull()
                assertThat(errorCode).isEqualTo(DRAFT_MISSING_PRICES)
                assertThat(toIssues()).containsExactly(
                    BulkProductImportIssue(code = DRAFT_MISSING_PRICES, message = NOTE_MESSAGE),
                )
            }
        }
    }

    @Test
    fun `row error from a translation key stores its code and reads it back as an issue`() {
        every { stringTranslator.get(any<LocaleKey>(), ERROR_KEY, *anyVararg()) } returns ERROR_MESSAGE
        every { stringTranslator.get(ERROR_KEY, *anyVararg()) } returns ERROR_MESSAGE
        val runToken = seedImportRun()

        sheetLogger(runToken, bufferRowNotes = false).logRowErrors(listOf(firstRow), stringTranslator.getError(ERROR_KEY))

        transactor.callReplicaReadOnly { session ->
            with(findDbLogs(session, runToken).single()) {
                assertThat(statusMessage).isEqualTo(ERROR_MESSAGE)
                assertThat(englishStatusMessage).isEqualTo(ERROR_MESSAGE)
                assertThat(errorCode).isEqualTo(ID_NAME_EXISTS)
                assertThat(toIssues()).containsExactly(
                    BulkProductImportIssue(code = ID_NAME_EXISTS, message = ERROR_MESSAGE, englishMessage = ERROR_MESSAGE),
                )
            }
        }
    }

    @Test
    fun `row error carrying a column identifier stores it and reads it back on its issue`() {
        val runToken = seedImportRun()
        val error = BulkImportError(
            englishMessage = ERROR_MESSAGE,
            localizedMessage = ERROR_MESSAGE,
            code = GROUP_REQUIRED_MISSING,
            columnIdentifier = SELLING_METHOD_COLUMN_IDENTIFIER,
        )

        sheetLogger(runToken, bufferRowNotes = false).logRowError(firstRow, error)

        transactor.callReplicaReadOnly { session ->
            with(findDbLogs(session, runToken).single()) {
                assertThat(errorColumnIdentifier).isEqualTo(SELLING_METHOD_COLUMN_IDENTIFIER)
                assertThat(toIssues()).containsExactly(
                    BulkProductImportIssue(
                        code = GROUP_REQUIRED_MISSING,
                        message = ERROR_MESSAGE,
                        englishMessage = ERROR_MESSAGE,
                        columnIdentifier = SELLING_METHOD_COLUMN_IDENTIFIER,
                    ),
                )
            }
        }
    }

    @Test
    fun `note carrying a column identifier stores it and reads it back on its issue`() {
        val runToken = seedImportRun()

        sheetLogger(runToken, bufferRowNotes = false).logRowWarning(
            firstRow,
            NOTE.copy(columnIdentifier = DESCRIPTION_COLUMN_IDENTIFIER),
        )

        transactor.callReplicaReadOnly { session ->
            with(findDbLogs(session, runToken).single()) {
                assertThat(errorColumnIdentifier).isEqualTo(DESCRIPTION_COLUMN_IDENTIFIER)
                assertThat(toIssues()).containsExactly(
                    BulkProductImportIssue(
                        code = DRAFT_MISSING_PRICES,
                        message = NOTE_MESSAGE,
                        columnIdentifier = DESCRIPTION_COLUMN_IDENTIFIER,
                    ),
                )
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `unmapped api exception is stored with the unexpected catalogs error and its message is still logged`() {
        every {
            stringTranslator.get(any<LocaleKey>(), UNEXPECTED_CATALOGS_ERROR_KEY, *anyVararg())
        } returns UNEXPECTED_CATALOGS_ERROR
        every { stringTranslator.get(UNEXPECTED_CATALOGS_ERROR_KEY, *anyVararg()) } returns UNEXPECTED_CATALOGS_ERROR
        val runToken = seedImportRun()

        sheetLogger(runToken, bufferRowNotes = false).logRowErrors(listOf(firstRow), badRequest(API_MESSAGE))

        transactor.callReplicaReadOnly { session ->
            with(findDbLogs(session, runToken).single()) {
                assertThat(errorCode).isEqualTo(CATALOGS_UNMAPPED)
                assertThat(toIssues()).containsExactly(
                    BulkProductImportIssue(
                        code = CATALOGS_UNMAPPED,
                        message = UNEXPECTED_CATALOGS_ERROR,
                        englishMessage = UNEXPECTED_CATALOGS_ERROR,
                    ),
                )
            }
        }
        assertThat(TestWarningAppender.takeEntries().single().throwable).hasMessage(API_MESSAGE)
    }

    @Test
    fun `catalogs error copy uses the value read from the logged rows`() {
        val rows = listOf(firstRow, secondRow)
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(
            runToken = runToken,
            bufferRowNotes = false,
            stringTranslator = FakeEnglishStringTranslator(),
            sharedErrorSheetArgsResolver = mockk {
                every { resolve(SheetArg.TARIFF_CODE, rows) } returns listOf(TARIFF_CODE, 1)
            },
        )
        val tariffCodeRejection = ApiError(
            statusCode = 400,
            message = API_MESSAGE,
            serviceErrorCode = TARIFF_CODE_UPDATE_SERVICE_ERROR_CODE,
        )

        sheetLogger.logRowErrors(rows, internalServiceException(tariffCodeRejection))

        assertThat(findLogs(runToken)).containsExactly(
            LogLine(firstRow.rowNumber, ERROR_INVALID_ROW, INVALID_TARIFF_CODE_ERROR, CATALOGS_VALIDATION),
            LogLine(secondRow.rowNumber, ERROR_INVALID_ROW, INVALID_TARIFF_CODE_ERROR, CATALOGS_VALIDATION),
        )
    }

    @Test
    fun `chunk, column and file errors store their codes`() {
        val runToken = seedImportRun()
        val sheetLogger = sheetLogger(runToken, bufferRowNotes = false)

        sheetLogger.logChunkErrors(
            ChunkMetadata(chunkKey = PRODUCT_NAME, rowNumbers = listOf(firstRow.rowNumber)),
            ERROR,
        )
        sheetLogger.logRowColumnErrors(
            rowNumber = secondRow.rowNumber,
            rowKey = PRODUCT_NAME,
            columnErrors = listOf(
                SheetParser.ColumnError(
                    error = BulkImportError(englishMessage = "", localizedMessage = "", code = CELL_TOO_LONG),
                    columnIdentifier = COLUMN_IDENTIFIER,
                ),
            ),
        )
        sheetLogger.logFileError(
            BulkImportError(englishMessage = "", localizedMessage = "", code = FILE_NO_VALID_ROWS),
        )

        assertThat(findLogs(runToken)).containsExactly(
            LogLine(firstRow.rowNumber, ERROR_INVALID_ROW, "", ID_NAME_EXISTS),
            LogLine(secondRow.rowNumber, ERROR_INVALID_ROW, "", CELL_TOO_LONG),
        )
        val fileErrorCodes = transactor.callReplicaReadOnly { session ->
            findFileLogs(session, runToken).map { it.errorCode }
        }
        assertThat(fileErrorCodes).containsExactly(FILE_NO_VALID_ROWS)
    }

    private fun sheetLogger(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        bufferRowNotes: Boolean,
        stringTranslator: StringTranslator = this.stringTranslator,
        sharedErrorSheetArgsResolver: SharedErrorSheetArgsResolver = mockk {
            every { resolve(any(), any()) } returns null
        },
    ): SheetLogger {
        return SheetLogger(
            runToken = runToken,
            bufferRowNotes = bufferRowNotes,
            transactor = transactor,
            importRunLogFactory = importRunLogFactory,
            stringTranslator = stringTranslator,
            sharedErrorSheetArgsResolver = sharedErrorSheetArgsResolver,
        )
    }

    private fun seedImportRun(): Token<BULK_PRODUCT_IMPORT_RUN> {
        return transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = Token.generate(),
                documentId = "test-doc",
                brandToken = Token.generate<BRAND>(),
                userToken = Token.generate<USER>(),
                type = BULK_UPLOADER,
            ).token
        }
    }

    private fun logProductsCreated(sheetLogger: SheetLogger, rows: List<ProductOrOptionDataRow>) {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            for (row in rows) {
                sheetLogger.logProductCreated(session, row, productToken, isDraft = true)
            }
        }
    }

    private fun findLogs(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<LogLine> {
        return transactor.callReplicaReadOnly { session ->
            findDbLogs(session, runToken).map { LogLine(it.rowNumber!!, it.status, it.statusMessage, it.errorCode) }
        }
    }

    private fun findDbLogs(session: ReadSession, runToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<DbCatalogsBulkProductImportRunLog> {
        return CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
            session = session,
            importRunId = CatalogsBulkProductImportRunQueries.findIdByToken(session, runToken),
            limit = LOG_LIMIT,
            lastRowNum = null,
            lastId = null,
            fileLevelNotesAtRunLevel = false,
        )
    }

    private fun findFileLogs(session: ReadSession, runToken: Token<BULK_PRODUCT_IMPORT_RUN>): List<DbCatalogsBulkProductImportRunLog> {
        return CatalogsBulkProductImportRunLogQueries.findRunLevelLogsByBulkProductImportRun(
            session = session,
            importRunToken = runToken,
            fileLevelNotesAtRunLevel = false,
        )
    }

    private data class LogLine(
        val rowNumber: Int,
        val status: ImportStatus,
        val statusMessage: String?,
        val errorCode: BulkProductImportIssue.Code?,
    )
}

private fun DbCatalogsBulkProductImportRunLog.toIssues(): List<BulkProductImportIssue> {
    val message = statusMessage
    if (status == ROW_SUCCESS || message == null) {
        return listOf()
    }
    return listOf(
        BulkProductImportIssue(
            code = errorCode,
            message = message,
            englishMessage = englishStatusMessage,
            columnIdentifier = errorColumnIdentifier,
        ),
    )
}

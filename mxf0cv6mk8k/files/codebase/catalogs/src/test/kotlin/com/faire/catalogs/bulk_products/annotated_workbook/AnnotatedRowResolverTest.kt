package com.faire.catalogs.bulk_products.annotated_workbook

import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedRow
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedRowResolver
import com.faire.catalogs.bulk_products.annotated_workbook.service.ImportRowLog
import com.faire.catalogs.bulk_products.annotated_workbook.service.ImportRowResult
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_MISSING_IMAGE
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_EXISTS
import com.faire.proto.data.BulkProductImportIssue.Code.PRICE_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.SYS_SIBLING_FAILED
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val ROW_NUMBER = 4
private const val DRAFT_NOTE = "Saved as Draft: missing image"
private const val MISSING_TYPE = "Product Type is missing"
private const val MISSING_PRICE = "Wholesale Price is missing"
private const val SIBLING_FAILED = "This line could not be processed because another line (5) of the product has errors"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AnnotatedRowResolverTest {
    private val productToken = Token.generate<PRODUCT>().id
    private val rowsWithIssues = mapOf(
        4 to rowWithIssues(GROUP_REQUIRED_MISSING),
        5 to rowWithIssues(ID_NAME_EXISTS),
        6 to rowWithIssues(null),
        7 to rowWithIssues(GROUP_REQUIRED_MISSING, PRICE_MISSING),
    )

    @Test
    fun `row with an error is not imported and drops its notes`() {
        val rows = AnnotatedRowResolver.combineLogsByRow(
            listOf(
                warning(DRAFT_NOTE, DRAFT_MISSING_IMAGE),
                error(MISSING_TYPE, GROUP_REQUIRED_MISSING),
                error(MISSING_PRICE, GROUP_REQUIRED_MISSING),
            ),
        )

        with(rows.getValue(ROW_NUMBER)) {
            assertThat(result).isEqualTo(ImportRowResult.NOT_IMPORTED)
            assertThat(issues.map { it.message }).containsExactly(MISSING_TYPE, MISSING_PRICE)
            assertThat(createdProductToken).isNull()
        }
    }

    @Test
    fun `sibling failure lines are kept as the row's issue`() {
        val rows = AnnotatedRowResolver.combineLogsByRow(listOf(error(SIBLING_FAILED, SYS_SIBLING_FAILED)))

        assertThat(rows.getValue(ROW_NUMBER).issues).containsExactly(issue(SIBLING_FAILED, SYS_SIBLING_FAILED))
    }

    @Test
    fun `saved row keeps its notes and exposes the created product token`() {
        val rows = AnnotatedRowResolver.combineLogsByRow(listOf(warning(DRAFT_NOTE, DRAFT_MISSING_IMAGE), success(ENTITY_CREATED_DRAFT)))

        with(rows.getValue(ROW_NUMBER)) {
            assertThat(result).isEqualTo(ImportRowResult.SAVED_AS_DRAFT)
            assertThat(issues).containsExactly(issue(DRAFT_NOTE, DRAFT_MISSING_IMAGE))
            assertThat(createdProductToken).isEqualTo(productToken)
        }
    }

    @ParameterizedTest
    @CsvSource(
        "ENTITY_CREATED, CREATED, true",
        "ENTITY_CREATED_DRAFT, SAVED_AS_DRAFT, true",
        "ENTITY_UPDATED, UPDATED, false",
        "ENTITY_UNCHANGED, UNCHANGED, false",
        "ENTITY_DELETED, DELETED, false",
    )
    fun `success action maps to a result and only creations expose the token`(
        action: EntityAction,
        expectedResult: ImportRowResult,
        exposesToken: Boolean,
    ) {
        val row = AnnotatedRowResolver.combineLogsByRow(listOf(success(action))).getValue(ROW_NUMBER)

        assertThat(row.result).isEqualTo(expectedResult)
        assertThat(row.createdProductToken).isEqualTo(productToken.takeIf { exposesToken })
    }

    @Test
    fun `row with only notes has no result`() {
        val row = AnnotatedRowResolver.combineLogsByRow(listOf(warning(DRAFT_NOTE, null))).getValue(ROW_NUMBER)

        assertThat(row.result).isNull()
        assertThat(row.issues.map { it.message }).containsExactly(DRAFT_NOTE)
    }

    @Test
    fun `repeated messages on a row are listed once`() {
        val row = AnnotatedRowResolver.combineLogsByRow(listOf(error(MISSING_TYPE, null), error(MISSING_TYPE, null))).getValue(ROW_NUMBER)

        assertThat(row.issues.map { it.message }).containsExactly(MISSING_TYPE)
    }

    @Test
    fun `logs are grouped by row number`() {
        val rows = AnnotatedRowResolver.combineLogsByRow(
            listOf(success(ENTITY_UPDATED), success(ENTITY_UNCHANGED).copy(rowNumber = ROW_NUMBER + 1)),
        )

        assertThat(rows.mapValues { it.value.result }).containsExactlyInAnyOrderEntriesOf(
            mapOf(ROW_NUMBER to ImportRowResult.UPDATED, ROW_NUMBER + 1 to ImportRowResult.UNCHANGED),
        )
    }

    @Test
    fun `request needs row numbers, issue codes, or failedRowsOnly to select rows`() {
        assertThat(AnnotatedRowResolver.hasRowSelection(BulkProductImportRunAnnotatedFileRequest())).isFalse()
        assertThat(AnnotatedRowResolver.hasRowSelection(BulkProductImportRunAnnotatedFileRequest(rowNumbers = listOf(6)))).isTrue()
        assertThat(
            AnnotatedRowResolver.hasRowSelection(BulkProductImportRunAnnotatedFileRequest(issueCodes = listOf(PRICE_MISSING))),
        ).isTrue()
        assertThat(AnnotatedRowResolver.hasRowSelection(BulkProductImportRunAnnotatedFileRequest(failedRowsOnly = true))).isTrue()
    }

    @Test
    fun `row numbers are selected as given`() {
        val request = BulkProductImportRunAnnotatedFileRequest(rowNumbers = listOf(6, 9))

        assertThat(AnnotatedRowResolver.selectedRowNumbers(request, rowsWithIssues)).containsExactlyInAnyOrder(6, 9)
    }

    @Test
    fun `issue codes select every row with any of them`() {
        val request = BulkProductImportRunAnnotatedFileRequest(issueCodes = listOf(GROUP_REQUIRED_MISSING))

        assertThat(AnnotatedRowResolver.selectedRowNumbers(request, rowsWithIssues)).containsExactlyInAnyOrder(4, 7)
    }

    @Test
    fun `row numbers and issue codes are combined`() {
        val request = BulkProductImportRunAnnotatedFileRequest(rowNumbers = listOf(6), issueCodes = listOf(ID_NAME_EXISTS))

        assertThat(AnnotatedRowResolver.selectedRowNumbers(request, rowsWithIssues)).containsExactlyInAnyOrder(5, 6)
    }

    @Test
    fun `failedRowsOnly selects not-imported rows`() {
        val rows = rowsWithIssues + (8 to AnnotatedRow(ImportRowResult.UPDATED, listOf(), null))
        val request = BulkProductImportRunAnnotatedFileRequest(failedRowsOnly = true)

        assertThat(AnnotatedRowResolver.selectedRowNumbers(request, rows)).containsExactlyInAnyOrder(4, 5, 6, 7)
    }

    @Test
    fun `failedRowsOnly ignores row numbers and issue codes`() {
        val request = BulkProductImportRunAnnotatedFileRequest(
            rowNumbers = listOf(8),
            issueCodes = listOf(ID_NAME_EXISTS),
            failedRowsOnly = true,
        )

        assertThat(AnnotatedRowResolver.selectedRowNumbers(request, rowsWithIssues)).containsExactlyInAnyOrder(4, 5, 6, 7)
    }

    @Test
    fun `failedRowsOnly with no failed rows selects none`() {
        val request = BulkProductImportRunAnnotatedFileRequest(failedRowsOnly = true)
        val rows = mapOf(4 to AnnotatedRow(ImportRowResult.UPDATED, listOf(), null))

        assertThat(AnnotatedRowResolver.selectedRowNumbers(request, rows)).isEmpty()
    }

    private fun success(action: EntityAction): ImportRowLog {
        return ImportRowLog(ROW_NUMBER, ROW_SUCCESS, action, productToken, listOf())
    }

    private fun error(message: String, code: BulkProductImportIssue.Code?): ImportRowLog {
        return ImportRowLog(ROW_NUMBER, ERROR_INVALID_ROW, null, null, listOf(issue(message, code)))
    }

    private fun warning(message: String, code: BulkProductImportIssue.Code?): ImportRowLog {
        return ImportRowLog(ROW_NUMBER, ROW_WARNING, null, null, listOf(issue(message, code)))
    }

    private fun issue(message: String, code: BulkProductImportIssue.Code?): BulkProductImportIssue {
        return BulkProductImportIssue(code = code, message = message)
    }

    private fun rowWithIssues(vararg codes: BulkProductImportIssue.Code?): AnnotatedRow {
        return AnnotatedRow(
            result = ImportRowResult.NOT_IMPORTED,
            issues = codes.map { issue("issue ${it?.name}", it) },
            createdProductToken = null,
        )
    }
}

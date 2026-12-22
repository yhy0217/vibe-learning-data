package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ErrorReportWriter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvError.Type.FATAL_EXCEPTION
import com.faire.proto.data.ProductCsvError.Type.INVALID_CELL_FORMAT
import com.faire.proto.data.ProductCsvError.Type.INVALID_PRODUCT
import com.faire.proto.data.ProductCsvError.Type.UNKNOWN_COLUMN
import com.faire.proto.data.ProductCsvImportJobStatus
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.fail
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ErrorReportWriterTest {

    @Test
    fun `writes nothing when the import had no errors`() {
        assertThat(report()).isEmpty()
    }

    @Test
    fun `writes an unknown column error without a row prefix`() {
        val report = report(
            ProductCsvError(
                type = UNKNOWN_COLUMN,
                columnNumber = 6,
                columnHeader = "Category",
                cellContents = "Category",
                description = "Skipping unknown column \"Category\" (#6)",
            ),
        )

        assertThat(report).isEqualTo("""Skipping unknown column "Category" (#6)""")
    }

    @Test
    fun `prefixes a row error with its row number`() {
        val report = report(
            ProductCsvError(type = INVALID_PRODUCT, rowNumber = 3, description = "Test exception"),
        )

        assertThat(report).isEqualTo("Row 3: Test exception")
    }

    @Test
    fun `lists every cell format error of a row in the order the parser reported them`() {
        val report = report(
            parserErrors(
                """
                Product Name,Active,Wholesale Price,Retail Price,Case Size,Care Instructions,Season
                Vanilla Candle,invalid,$6.00,$11.99,invalid,scrub hard,no season
                """.trimIndent(),
            ),
        )

        assertThat(report).isEqualTo(
            """
            Row 2: column "Active" (#2) has invalid value "invalid": please use BOOLEAN format
            Row 2: column "Case Size" (#5) has invalid value "invalid": please use INTEGER format
            Row 2: column "Care Instructions" (#6) has invalid value "scrub hard": scrub hard is not a valid care instruction option
            Row 2: column "Season" (#7) has invalid value "no season": no season is not a valid season option
            """.trimIndent(),
        )
    }

    @Test
    fun `puts row errors in their own section below the errors that have no row`() {
        val report = report(
            ProductCsvError(
                type = UNKNOWN_COLUMN,
                columnNumber = 6,
                columnHeader = "Size",
                cellContents = "Size",
                description = "Skipping unknown column \"Size\" (#6)",
            ),
            cellFormatError(2, "Active", "invalid", "please use BOOLEAN format"),
            cellFormatError(5, "Case Size", "invalid", "please use INTEGER format"),
        )

        assertThat(report).isEqualTo(
            """
            Skipping unknown column "Size" (#6)

            Row 2: column "Active" (#2) has invalid value "invalid": please use BOOLEAN format
            Row 2: column "Case Size" (#5) has invalid value "invalid": please use INTEGER format
            """.trimIndent(),
        )
    }

    @Test
    fun `keeps a fatal exception in the section without row numbers`() {
        val report = report(
            ProductCsvError(
                type = FATAL_EXCEPTION,
                description = "java.lang.IllegalStateException thrown with message boom. Op: op-1",
            ),
            ProductCsvError(type = INVALID_PRODUCT, rowNumber = 2, description = "Test exception"),
        )

        assertThat(report).isEqualTo(
            """
            java.lang.IllegalStateException thrown with message boom. Op: op-1

            Row 2: Test exception
            """.trimIndent(),
        )
    }

    private fun report(vararg errors: ProductCsvError): String = report(errors.toList())

    private fun report(errors: List<ProductCsvError>): String =
        ErrorReportWriter(ProductCsvImportJobStatus(errors = errors)).write()

    private fun parserErrors(csv: String): List<ProductCsvError> =
        when (val result = ProductCsvConversionFixture().prepare(csv).rowGroups) {
            is CsvResult.Success -> fail("Expected the csv to fail preparation")
            is CsvResult.Failure -> result.error
        }

    private fun cellFormatError(
        columnNumber: Long,
        columnHeader: String,
        cell: String,
        message: String,
    ): ProductCsvError = ProductCsvError(
        type = INVALID_CELL_FORMAT,
        rowNumber = 2,
        columnNumber = columnNumber,
        columnHeader = columnHeader,
        cellContents = cell,
        description = "column \"$columnHeader\" (#$columnNumber) has invalid value \"$cell\": $message",
    )
}

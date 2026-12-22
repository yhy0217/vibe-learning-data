package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnMapping
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParser
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.proto.data.ProductCsvError
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.fail
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CSV_IMPORT)
internal class ProductRowParserTest {
    private val allColumnTypes = ProductColumnType.entries.toTypedArray()

    private fun makeParser(vararg headers: String): ProductRowParser {
        val mapping = ProductColumnMapping(
            columnTypes = allColumnTypes,
            headerRow = Row(headers.toList(), 1),
        )
        return ProductRowParser(mapping)
    }

    @Test
    fun `validates formatting of wholesale price column`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "xyz", "$11.99", "2"), 2))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "xyz",
                columnHeader = "Wholesale Price",
                rowNumber = 2,
                columnNumber = 3,
                description = "column \"Wholesale Price\" (#3) has invalid value \"xyz\": please use MONEY format",
            ),
        )
    }

    @Test
    fun `validates formatting of retail price column`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "$6.00", "xyz", "2"), 2))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "xyz",
                columnHeader = "Retail Price",
                rowNumber = 2,
                columnNumber = 4,
                description = "column \"Retail Price\" (#4) has invalid value \"xyz\": please use MONEY format",
            ),
        )
    }

    @Test
    fun `validates formatting of active column`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "yes", "$6.00", "$11.99", "2"), 2))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "yes",
                columnHeader = "Active",
                rowNumber = 2,
                columnNumber = 2,
                description = "column \"Active\" (#2) has invalid value \"yes\": please use BOOLEAN format",
            ),
        )
    }

    @Test
    fun `validates formatting of case size column`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "$6.00", "$11.99", "N/A"), 2))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "N/A",
                columnHeader = "Case Size",
                rowNumber = 2,
                columnNumber = 5,
                description = "column \"Case Size\" (#5) has invalid value \"N/A\": please use INTEGER format",
            ),
        )
    }

    @Test
    fun `validates formatting of image column`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size", "Image")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "$6.00", "$11.99", "2", "abc"), 2))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "abc",
                columnHeader = "Image",
                rowNumber = 2,
                columnNumber = 6,
                description = "column \"Image\" (#6) has invalid value \"abc\": \"abc\" is not a valid URL",
            ),
        )
    }

    @Test
    fun `validates formatting of multiple cells on the same line`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "FREE", "$1.00", "N/A"), 2))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "FREE",
                columnHeader = "Wholesale Price",
                rowNumber = 2,
                columnNumber = 3,
                description = "column \"Wholesale Price\" (#3) has invalid value \"FREE\": please use MONEY format",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "N/A",
                columnHeader = "Case Size",
                rowNumber = 2,
                columnNumber = 5,
                description = "column \"Case Size\" (#5) has invalid value \"N/A\": please use INTEGER format",
            ),
        )
    }

    @Test
    fun `validates formatting of multiple lines`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val row2Result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "FREE", "$1.00", "6"), 2))
        val row3Result = parser.parseRow(Row(listOf("Lavender Candle", "False", "FREE", "$1.00", "6"), 3))

        assertFailureErrors(row2Result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "FREE",
                columnHeader = "Wholesale Price",
                rowNumber = 2,
                columnNumber = 3,
                description = "column \"Wholesale Price\" (#3) has invalid value \"FREE\": please use MONEY format",
            ),
        )
        assertFailureErrors(row3Result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "FREE",
                columnHeader = "Wholesale Price",
                rowNumber = 3,
                columnNumber = 3,
                description = "column \"Wholesale Price\" (#3) has invalid value \"FREE\": please use MONEY format",
            ),
        )
    }

    @Test
    fun `trims surrounding whitespace off every cell before parsing it`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size", "SKU")

        val result = parser.parseRow(
            Row(listOf("  Vanilla Candle  ", " False ", " $6.00 ", "  $11.99", "2  ", " VA-CN "), 2),
        )

        val data = assertSuccessData(result)
        assertThat(data.name).isEqualTo("Vanilla Candle")
        assertThat(data.active).isFalse()
        assertThat(data.wholesalePriceCents).isEqualTo(6_00L)
        assertThat(data.retailPriceCents).isEqualTo(11_99L)
        assertThat(data.unitMultiplier).isEqualTo(2L)
        assertThat(data.brandCode).isEqualTo("VA-CN")
    }

    @Test
    fun `treats a whitespace-only cell as absent`() {
        val parser = makeParser("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size")

        val result = parser.parseRow(Row(listOf("Vanilla Candle", "False", "   ", "  ", " "), 2))

        val data = assertSuccessData(result)
        assertThat(data.wholesalePriceCents).isNull()
        assertThat(data.retailPriceCents).isNull()
        assertThat(data.unitMultiplier).isNull()
    }

    @Test
    fun `accepts a made in country given as a country name or an alpha-3 code`() {
        val parser = makeMadeInCountryParser()

        val nameResult = parser.parseRow(row(madeInCountry = "Canada"))
        val codeResult = parser.parseRow(row(madeInCountry = "CAN"))

        assertThat(assertSuccessData(nameResult).madeInCountry).isEqualTo("Canada")
        assertThat(assertSuccessData(codeResult).madeInCountry).isEqualTo("CAN")
    }

    @Test
    fun `validates formatting of made in country column`() {
        val parser = makeMadeInCountryParser()

        val result = parser.parseRow(row(madeInCountry = "Chezofakecountry"))

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "Chezofakecountry",
                columnHeader = "Made in Country",
                rowNumber = 2,
                columnNumber = 7,
                description = "column \"Made in Country\" (#7) has invalid value \"Chezofakecountry\": " +
                    "Chezofakecountry is not a valid country",
            ),
        )
    }

    @Test
    fun `validates formatting of care instructions and season columns together`() {
        val parser = makeParser(
            "Product Name",
            "Active",
            "Wholesale Price",
            "Retail Price",
            "Case Size",
            "Care Instructions",
            "Season",
        )

        val result = parser.parseRow(
            Row(listOf("Vanilla Candle", "invalid", "$6.00", "$11.99", "invalid", "scrub hard", "no season"), 2),
        )

        assertFailureErrors(result).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "invalid",
                columnHeader = "Active",
                rowNumber = 2,
                columnNumber = 2,
                description = "column \"Active\" (#2) has invalid value \"invalid\": please use BOOLEAN format",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "invalid",
                columnHeader = "Case Size",
                rowNumber = 2,
                columnNumber = 5,
                description = "column \"Case Size\" (#5) has invalid value \"invalid\": please use INTEGER format",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "scrub hard",
                columnHeader = "Care Instructions",
                rowNumber = 2,
                columnNumber = 6,
                description = "column \"Care Instructions\" (#6) has invalid value \"scrub hard\": " +
                    "scrub hard is not a valid care instruction option",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_CELL_FORMAT,
                cellContents = "no season",
                columnHeader = "Season",
                rowNumber = 2,
                columnNumber = 7,
                description = "column \"Season\" (#7) has invalid value \"no season\": " +
                    "no season is not a valid season option",
            ),
        )
    }

    private fun makeMadeInCountryParser(): ProductRowParser = makeParser(
        "Product Name",
        "Active",
        "Description",
        "Wholesale Price",
        "Retail Price",
        "Case Size",
        "Made in Country",
    )

    private fun row(madeInCountry: String): Row = Row(
        listOf("Shrek T-Shirt", "False", "Funny shirt that kids love.", "$4.00", "$9.99", "2", madeInCountry),
        2,
    )

    private fun assertSuccessData(
        result: CsvResult<ParsedRow<ProductRowParseData>, List<ProductCsvError>>,
    ): ProductRowParseData = when (result) {
        is CsvResult.Success -> result.value.data
        is CsvResult.Failure -> fail("Result must be a Success, got ${result.error}")
    }

    private fun assertFailureErrors(
        result: CsvResult<*, List<ProductCsvError>>,
    ) = when (result) {
        is CsvResult.Failure -> assertThat(result.error)
        is CsvResult.Success -> fail("Result must be a Failure")
    }
}

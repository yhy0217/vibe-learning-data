package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnMapping
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowGroup
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowGroupValidator
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.proto.data.ProductCsvError
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CSV_IMPORT)
internal class ProductRowGroupValidatorTest {
    private val allColumnTypes = ProductColumnType.entries.toTypedArray()

    private fun makeMapping(vararg headers: String): ProductColumnMapping = ProductColumnMapping(
        columnTypes = allColumnTypes,
        headerRow = Row(headers.toList(), 1),
    )

    private fun parsedRow(number: Int, data: ProductRowParseData): ParsedRow<ProductRowParseData> =
        ParsedRow(Row(listOf(), number), data)

    @Test
    fun `validates shorthand mixed with longhand`() {
        val mapping = makeMapping(
            "Product Name",
            "Active",
            "Wholesale Price",
            "Retail Price",
            "Case Size",
            "Option 1 Name",
            "Option 1 Value",
        )

        val productRow = parsedRow(
            number = 2,
            data = ProductRowParseData(wholesalePriceCents = 800L, retailPriceCents = 1799L, option1Name = "Size"),
        )
        val optionRow1 = parsedRow(
            number = 3,
            data = ProductRowParseData(wholesalePriceCents = 900L, retailPriceCents = 1999L, option1Value = "S"),
        )
        val optionRow2 = parsedRow(
            number = 4,
            data = ProductRowParseData(wholesalePriceCents = 900L, retailPriceCents = 1999L, option1Name = "Size", option1Value = "M"),
        )
        val group = ProductRowGroup(listOf(productRow, optionRow1, optionRow2))

        val validator = ProductRowGroupValidator(group, mapping)
        validator.validate()

        assertThat(validator.getErrors()).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_SHORTHAND,
                cellContents = null,
                columnHeader = "Wholesale Price",
                rowNumber = 2,
                columnNumber = 3,
                description = "invalid shorthand",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_SHORTHAND,
                cellContents = null,
                columnHeader = "Retail Price",
                rowNumber = 2,
                columnNumber = 4,
                description = "invalid shorthand",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_SHORTHAND,
                cellContents = null,
                columnHeader = "Option 1 Name",
                rowNumber = 2,
                columnNumber = 6,
                description = "invalid shorthand",
            ),
        )
    }

    @Test
    fun `validates shorthand against a group with a single option row`() {
        val mapping = makeMapping(
            "Product Name",
            "Active",
            "Wholesale Price",
            "Retail Price",
            "Case Size",
            "Option 1 Name",
            "Option 1 Value",
        )

        val productRow = parsedRow(number = 2, data = ProductRowParseData(wholesalePriceCents = 800L))
        val optionRow = parsedRow(
            number = 3,
            data = ProductRowParseData(wholesalePriceCents = 900L, option1Value = "S"),
        )
        val group = ProductRowGroup(listOf(productRow, optionRow))

        val validator = ProductRowGroupValidator(group, mapping)
        validator.validate()

        assertThat(validator.getErrors()).containsExactly(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_SHORTHAND,
                cellContents = null,
                columnHeader = "Wholesale Price",
                rowNumber = 2,
                columnNumber = 3,
                description = "invalid shorthand",
            ),
        )
    }

    @Test
    fun `validates that image columns should be left-filled`() {
        val mapping = makeMapping(
            "Product Name",
            "Active",
            "Wholesale Price",
            "Retail Price",
            "Case Size",
            "Image",
            "Image",
        )

        val productRow = parsedRow(
            number = 2,
            data = ProductRowParseData(images = listOf(null, "http://i/img.jpg".toHttpUrl())),
        )
        val group = ProductRowGroup(listOf(productRow))

        val validator = ProductRowGroupValidator(group, mapping)
        validator.validate()

        assertThat(validator.getErrors()).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.MISSING_IMAGES,
                rowNumber = 2,
                description = "images are missing",
            ),
        )
    }
}

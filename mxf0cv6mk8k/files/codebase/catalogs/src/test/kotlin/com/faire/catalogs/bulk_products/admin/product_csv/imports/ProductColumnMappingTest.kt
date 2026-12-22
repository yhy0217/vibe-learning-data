package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnMapping
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductColumnType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.rows.Row
import com.faire.proto.data.ProductCsvError
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CSV_IMPORT)
internal class ProductColumnMappingTest {
    private val allColumnTypes = ProductColumnType.entries.toTypedArray()

    @Test
    fun `trims whitespace from headers before matching`() {
        val mapping = ProductColumnMapping(
            columnTypes = allColumnTypes,
            headerRow = Row(listOf("Product Name  ", " Active", " Wholesale Price "), 1),
        )

        assertThat(mapping.getMissingRequiredColumnErrors()).isEmpty()
        assertThat(mapping.getDuplicateColumnErrors()).isEmpty()
        assertThat(mapping.getUnmappedColumnErrors()).isEmpty()
    }

    @Test
    fun `warns about unknown header cells`() {
        val mapping = ProductColumnMapping(
            columnTypes = allColumnTypes,
            headerRow = Row(listOf("Product Name", "Active", "Unknown 1", "ABC"), 1),
        )

        assertThat(mapping.getUnmappedColumnErrors()).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.UNKNOWN_COLUMN,
                cellContents = "Unknown 1",
                columnHeader = "Unknown 1",
                columnNumber = 3,
                description = "Skipping unknown column \"Unknown 1\" (#3)",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.UNKNOWN_COLUMN,
                cellContents = "ABC",
                columnHeader = "ABC",
                columnNumber = 4,
                description = "Skipping unknown column \"ABC\" (#4)",
            ),
        )
    }

    @Test
    fun `reports the whole unknown header, leaving truncation to persistence`() {
        val longHeader = "1--------0".repeat(30)

        val mapping = ProductColumnMapping(
            columnTypes = allColumnTypes,
            headerRow = Row(
                listOf("Product Name", "Active", "Wholesale Price", "Retail Price", "Case Size", longHeader),
                1,
            ),
        )

        assertThat(mapping.getUnmappedColumnErrors()).containsExactly(
            ProductCsvError(
                type = ProductCsvError.Type.UNKNOWN_COLUMN,
                cellContents = longHeader,
                columnHeader = longHeader,
                columnNumber = 6,
                description = "Skipping unknown column \"$longHeader\" (#6)",
            ),
        )
    }

    @Test
    fun `validates required columns`() {
        val mapping = ProductColumnMapping(
            columnTypes = allColumnTypes,
            headerRow = Row(listOf("Product Name", "Wholesale Price", "Retail Price", "Case Size"), 1),
        )

        assertThat(mapping.getMissingRequiredColumnErrors()).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.MISSING_COLUMN,
                description = "the following columns are required: Active",
            ),
        )
    }

    @Test
    fun `validates duplicated single columns`() {
        val mapping = ProductColumnMapping(
            columnTypes = allColumnTypes,
            headerRow = Row(
                listOf("Product Name", "Product Name", "Active", "Active", "Active", "Wholesale Price"),
                1,
            ),
        )

        assertThat(mapping.getDuplicateColumnErrors()).containsExactlyInAnyOrder(
            ProductCsvError(
                type = ProductCsvError.Type.DUPLICATE_COLUMN,
                cellContents = "Product Name",
                columnHeader = "Product Name",
                columnNumber = 2,
                description = "there should only be one \"Product Name\" column",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.DUPLICATE_COLUMN,
                cellContents = "Active",
                columnHeader = "Active",
                columnNumber = 4,
                description = "there should only be one \"Active\" column",
            ),
            ProductCsvError(
                type = ProductCsvError.Type.DUPLICATE_COLUMN,
                cellContents = "Active",
                columnHeader = "Active",
                columnNumber = 5,
                description = "there should only be one \"Active\" column",
            ),
        )
    }
}

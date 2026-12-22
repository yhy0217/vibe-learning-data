package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductOptionRowClassification
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowClassification
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowClassifier
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.proto.data.ProductCsvError
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.fail
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductRowClassifierTest {
    @Test
    fun `row with product token is classified as a product`() {
        val parsedRow = ParsedRow(
            Row(listOf("p_12345"), 1),
            ProductRowParseData(
                token = "p_12345",
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Success -> {
                assertThat(result.value).isInstanceOf(ProductRowClassification::class.java)
                assertThat(result.value.parsedRow).isEqualTo(parsedRow)
            }
            is CsvResult.Failure -> {
                fail("Result must be a Success")
            }
        }
    }

    @Test
    fun `row with product option token is classified as a product`() {
        val parsedRow = ParsedRow(
            Row(listOf("po_12345"), 1),
            ProductRowParseData(
                token = "po_12345",
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Success -> {
                assertThat(result.value).isInstanceOf(ProductOptionRowClassification::class.java)
                assertThat(result.value.parsedRow).isEqualTo(parsedRow)
            }
            is CsvResult.Failure -> {
                fail("Result must be a Success")
            }
        }
    }

    @Test
    fun `row with only required product fields is classified as a product`() {
        val parsedRow = ParsedRow(
            Row(listOf("Vanilla Flavored Candle", "12"), 1),
            ProductRowParseData(
                name = "Vanilla Flavored Candle",
                unitMultiplier = 12,
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Success -> {
                assertThat(result.value).isInstanceOf(ProductRowClassification::class.java)
                assertThat(result.value.parsedRow).isEqualTo(parsedRow)
            }
            is CsvResult.Failure -> {
                fail("Result must be a Success")
            }
        }
    }

    @Test
    fun `row identified only by its case size is classified as a product`() {
        val parsedRow = ParsedRow(
            Row(listOf("12"), 1),
            ProductRowParseData(
                unitMultiplier = 12,
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Success -> {
                assertThat(result.value).isInstanceOf(ProductRowClassification::class.java)
                assertThat(result.value.parsedRow).isEqualTo(parsedRow)
            }
            is CsvResult.Failure -> {
                fail("Result must be a Success")
            }
        }
    }

    @Test
    fun `row with only required product option fields is classified as a product option`() {
        val parsedRow = ParsedRow(
            Row(listOf("Small"), 1),
            ProductRowParseData(
                option1Value = "Small",
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Success -> {
                assertThat(result.value).isInstanceOf(ProductOptionRowClassification::class.java)
                assertThat(result.value.parsedRow).isEqualTo(parsedRow)
            }
            is CsvResult.Failure -> {
                fail("Result must be a Success")
            }
        }
    }

    @Test
    fun `row with both required product option and product fields is classified as a failure`() {
        val parsedRow = ParsedRow(
            Row(listOf("Vanilla Flavored Candle", "12", "Small"), 1),
            ProductRowParseData(
                name = "Vanilla Flavored Candle",
                unitMultiplier = 12,
                option1Value = "Small",
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Failure -> {
                assertThat(result.error).isEqualTo(
                    ProductCsvError(
                        type = ProductCsvError.Type.CLASSIFICATION_ERROR,
                        rowNumber = 1L,
                        description = "has product and option fields",
                    ),
                )
            }
            is CsvResult.Success -> {
                fail("Result must be a Failure")
            }
        }
    }

    @Test
    fun `row with invalid token is classified as a failure`() {
        val parsedRow = ParsedRow(
            Row(listOf("bad_tok"), 2),
            ProductRowParseData(
                token = "bad_tok",
            ),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Failure -> {
                assertThat(result.error).isEqualTo(
                    ProductCsvError(
                        type = ProductCsvError.Type.CLASSIFICATION_ERROR,
                        rowNumber = 2L,
                        description = "invalid token \"bad_tok\"",
                    ),
                )
            }
            is CsvResult.Success -> {
                fail("Result must be a Failure")
            }
        }
    }

    @Test
    fun `row without any required fields is classified as a failure`() {
        val parsedRow = ParsedRow(
            Row(listOf(), 1),
            ProductRowParseData(),
        )

        when (val result = ProductRowClassifier.classify(parsedRow)) {
            is CsvResult.Failure -> {
                assertThat(result.error).isEqualTo(
                    ProductCsvError(
                        type = ProductCsvError.Type.CLASSIFICATION_ERROR,
                        rowNumber = 1L,
                        description = "missing required fields",
                    ),
                )
            }
            is CsvResult.Success -> {
                fail("Result must be a Failure")
            }
        }
    }
}

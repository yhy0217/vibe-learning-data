package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.metrics.AmtccValidationMetric
import com.faire.catalogs.products.tax.classification.service.AmtccCategoryResultRow
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultValidator
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionResultRow
import com.faire.catalogs.products.tax.classification.service.CategoryValidationOutcome
import com.faire.catalogs.products.tax.classification.service.ProductOptionValidationOutcome
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.TAXES)
@ExtendWith(TestMetricsExtension::class)
internal class AmtccClassificationResultValidatorTest {

    private val validator = AmtccClassificationResultValidator()

    @Test
    fun `validateProductOptionRow returns Valid for well-formed row`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "po_abc123",
            recommendedAvataxCode = "PF050302",
            recommendedAvataxCodeDescription = "Food supplements",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Valid::class.java)
        val valid = result as ProductOptionValidationOutcome.Valid
        assertThat(valid.productOptionToken.id).isEqualTo("po_abc123")
        assertThat(valid.avalaraTaxCode).isEqualTo("PF050302")
    }

    @Test
    fun `validateProductOptionRow returns Valid for P0000000 code`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "po_abc12345",
            recommendedAvataxCode = "P0000000",
            recommendedAvataxCodeDescription = "Tangible personal property",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Valid::class.java)
    }

    @Test
    fun `validateProductOptionRow returns Valid for short special codes`() {
        val frRow = AmtccProductOptionResultRow(
            productOptionToken = "po_abc12345",
            recommendedAvataxCode = "FR",
            recommendedAvataxCodeDescription = "Freight",
        )
        assertThat(validator.validateProductOptionRow(frRow)).isInstanceOf(ProductOptionValidationOutcome.Valid::class.java)

        val ntRow = AmtccProductOptionResultRow(
            productOptionToken = "po_abc12345",
            recommendedAvataxCode = "NT",
            recommendedAvataxCodeDescription = "Non-taxable",
        )
        assertThat(validator.validateProductOptionRow(ntRow)).isInstanceOf(ProductOptionValidationOutcome.Valid::class.java)
    }

    @Test
    fun `validateProductOptionRow returns Invalid when product option token is empty`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "",
            recommendedAvataxCode = "PF050302",
            recommendedAvataxCodeDescription = "",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Invalid::class.java)
        assertThat((result as ProductOptionValidationOutcome.Invalid).reason).contains("product_option_token")
    }

    @Test
    fun `validateProductOptionRow returns Invalid when product option token is malformed`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "not_a_valid_token",
            recommendedAvataxCode = "PF050302",
            recommendedAvataxCodeDescription = "",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Invalid::class.java)
    }

    @Test
    fun `validateProductOptionRow returns Invalid when tax code is empty`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "po_abc123",
            recommendedAvataxCode = "",
            recommendedAvataxCodeDescription = "",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Invalid::class.java)
        assertThat((result as ProductOptionValidationOutcome.Invalid).reason).contains("recommended_avatax_code")
    }

    @Test
    fun `validateProductOptionRow returns Invalid when tax code format is wrong`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "po_abc123",
            recommendedAvataxCode = "123INVALID",
            recommendedAvataxCodeDescription = "",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Invalid::class.java)
        assertThat((result as ProductOptionValidationOutcome.Invalid).reason).contains("Invalid tax code format")
    }

    @Test
    fun `validateProductOptionRow returns Invalid for single character tax code`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "po_abc123",
            recommendedAvataxCode = "P",
            recommendedAvataxCodeDescription = "",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Invalid::class.java)
    }

    @Test
    fun `validateProductOptionRow trims whitespace from fields`() {
        val row = AmtccProductOptionResultRow(
            productOptionToken = "  po_abc123  ",
            recommendedAvataxCode = "  PF050302  ",
            recommendedAvataxCodeDescription = "  desc  ",
        )

        val result = validator.validateProductOptionRow(row)

        assertThat(result).isInstanceOf(ProductOptionValidationOutcome.Valid::class.java)
        assertThat((result as ProductOptionValidationOutcome.Valid).avalaraTaxCode).isEqualTo("PF050302")
    }

    @Test
    fun `validateCategoryRow returns Valid for well-formed row`() {
        val row = AmtccCategoryResultRow(
            taxonomyTypeToken = "tt_abc12345",
            taxCode = "PC040202",
            taxCodeDescription = "Chocolate",
        )

        val result = validator.validateCategoryRow(row)

        assertThat(result).isInstanceOf(CategoryValidationOutcome.Valid::class.java)
        val valid = result as CategoryValidationOutcome.Valid
        assertThat(valid.taxonomyTypeToken.id).isEqualTo("tt_abc12345")
        assertThat(valid.avalaraTaxCode).isEqualTo("PC040202")
    }

    @Test
    fun `validateCategoryRow returns Invalid when taxonomy type token is empty`() {
        val row = AmtccCategoryResultRow(
            taxonomyTypeToken = "",
            taxCode = "PC040202",
            taxCodeDescription = "",
        )

        val result = validator.validateCategoryRow(row)

        assertThat(result).isInstanceOf(CategoryValidationOutcome.Invalid::class.java)
        assertThat((result as CategoryValidationOutcome.Invalid).reason).contains("taxonomy_type_token")
    }

    @Test
    fun `validateCategoryRow returns Invalid when taxonomy type token is malformed`() {
        val row = AmtccCategoryResultRow(
            taxonomyTypeToken = "not_a_valid_token",
            taxCode = "PC040202",
            taxCodeDescription = "",
        )

        val result = validator.validateCategoryRow(row)

        assertThat(result).isInstanceOf(CategoryValidationOutcome.Invalid::class.java)
    }

    @Test
    fun `validateCategoryRow returns Invalid when tax code is empty`() {
        val row = AmtccCategoryResultRow(
            taxonomyTypeToken = "tt_abc12345",
            taxCode = "",
            taxCodeDescription = "",
        )

        val result = validator.validateCategoryRow(row)

        assertThat(result).isInstanceOf(CategoryValidationOutcome.Invalid::class.java)
        assertThat((result as CategoryValidationOutcome.Invalid).reason).contains("TaxCode")
    }

    @Test
    fun `validateCategoryRow returns Invalid when tax code format is wrong`() {
        val row = AmtccCategoryResultRow(
            taxonomyTypeToken = "tt_abc12345",
            taxCode = "123",
            taxCodeDescription = "",
        )

        val result = validator.validateCategoryRow(row)

        assertThat(result).isInstanceOf(CategoryValidationOutcome.Invalid::class.java)
        assertThat((result as CategoryValidationOutcome.Invalid).reason).contains("Invalid tax code format")
    }

    @Test
    fun `validateCategoryRow trims whitespace from fields`() {
        val row = AmtccCategoryResultRow(
            taxonomyTypeToken = "  tt_abc12345  ",
            taxCode = "  P0000000  ",
            taxCodeDescription = "  desc  ",
        )

        val result = validator.validateCategoryRow(row)

        assertThat(result).isInstanceOf(CategoryValidationOutcome.Valid::class.java)
        val valid = result as CategoryValidationOutcome.Valid
        assertThat(valid.taxonomyTypeToken.id).isEqualTo("tt_abc12345")
        assertThat(valid.avalaraTaxCode).isEqualTo("P0000000")
    }

    @Test
    fun `validateProductOptionBatch categorizes mixed rows and records metrics`() {
        val rows = listOf(
            AmtccProductOptionResultRow("po_valid", "PF050302", "desc"),
            AmtccProductOptionResultRow("", "PF050302", "desc"),
            AmtccProductOptionResultRow("po_valid2", "PC040202", "desc"),
            AmtccProductOptionResultRow("po_bad_code", "123INVALID", "desc"),
        )

        val result = validator.validateProductOptionBatch(rows)

        assertThat(result.valid).hasSize(2)
        assertThat(result.invalid).hasSize(2)
        assertThat(result.totalCount).isEqualTo(4)

        assertThatMetric(AmtccValidationMetric)
            .withLabels(
                AmtccValidationMetric.Labels.FILE_TYPE withValue AmtccValidationMetric.FileType.PRODUCT_OPTION,
                AmtccValidationMetric.Labels.OUTCOME withValue AmtccValidationMetric.Outcome.VALID,
            )
            .hasCountOf(2)

        assertThatMetric(AmtccValidationMetric)
            .withLabels(
                AmtccValidationMetric.Labels.FILE_TYPE withValue AmtccValidationMetric.FileType.PRODUCT_OPTION,
                AmtccValidationMetric.Labels.OUTCOME withValue AmtccValidationMetric.Outcome.INVALID,
            )
            .hasCountOf(2)
    }

    @Test
    fun `validateCategoryBatch categorizes mixed rows and records metrics`() {
        val rows = listOf(
            AmtccCategoryResultRow("tt_valid123", "PC040202", "Chocolate"),
            AmtccCategoryResultRow("", "PC040202", ""),
            AmtccCategoryResultRow("tt_valid456", "P0000000", "Tangible"),
        )

        val result = validator.validateCategoryBatch(rows)

        assertThat(result.valid).hasSize(2)
        assertThat(result.invalid).hasSize(1)
        assertThat(result.totalCount).isEqualTo(3)

        assertThatMetric(AmtccValidationMetric)
            .withLabels(
                AmtccValidationMetric.Labels.FILE_TYPE withValue AmtccValidationMetric.FileType.CATEGORY,
                AmtccValidationMetric.Labels.OUTCOME withValue AmtccValidationMetric.Outcome.VALID,
            )
            .hasCountOf(2)

        assertThatMetric(AmtccValidationMetric)
            .withLabels(
                AmtccValidationMetric.Labels.FILE_TYPE withValue AmtccValidationMetric.FileType.CATEGORY,
                AmtccValidationMetric.Labels.OUTCOME withValue AmtccValidationMetric.Outcome.INVALID,
            )
            .hasCountOf(1)
    }

    @Test
    fun `validateProductOptionBatch returns empty lists for empty input`() {
        val result = validator.validateProductOptionBatch(listOf())

        assertThat(result.valid).isEmpty()
        assertThat(result.invalid).isEmpty()
        assertThat(result.totalCount).isEqualTo(0)
    }

    @Test
    fun `validateCategoryBatch returns empty lists for empty input`() {
        val result = validator.validateCategoryBatch(listOf())

        assertThat(result.valid).isEmpty()
        assertThat(result.invalid).isEmpty()
        assertThat(result.totalCount).isEqualTo(0)
    }
}

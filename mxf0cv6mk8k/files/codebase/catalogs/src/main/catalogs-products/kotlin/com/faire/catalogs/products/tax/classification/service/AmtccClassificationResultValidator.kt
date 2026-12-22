package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.products.tax.classification.metrics.AmtccValidationMetric
import com.faire.catalogs.products.tax.classification.metrics.AmtccValidationMetric.FileType
import com.faire.catalogs.products.tax.classification.metrics.AmtccValidationMetric.Outcome
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

private val AVATAX_CODE_PATTERN = Regex("^[A-Z][A-Z0-9]{1,7}$")

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationResultValidator @Inject constructor() {

    fun validateProductOptionRow(row: AmtccProductOptionResultRow): ProductOptionValidationOutcome {
        val productOptionToken = row.productOptionToken.trim().toTokenOrNull<PRODUCT_OPTION>()
        if (productOptionToken == null) {
            return ProductOptionValidationOutcome.Invalid(
                reason = "Missing or malformed product_option_token: '${row.productOptionToken}'",
                rawRow = row,
            )
        }

        val avataxCode = row.recommendedAvataxCode.trim()
        if (avataxCode.isEmpty()) {
            return ProductOptionValidationOutcome.Invalid(
                reason = "Missing recommended_avatax_code for ${row.productOptionToken}",
                rawRow = row,
            )
        }

        if (!AVATAX_CODE_PATTERN.matches(avataxCode)) {
            return ProductOptionValidationOutcome.Invalid(
                reason = "Invalid tax code format '$avataxCode' for ${row.productOptionToken}",
                rawRow = row,
            )
        }

        return ProductOptionValidationOutcome.Valid(
            productOptionToken = productOptionToken,
            avalaraTaxCode = avataxCode,
        )
    }

    fun validateCategoryRow(row: AmtccCategoryResultRow): CategoryValidationOutcome {
        val taxonomyTypeToken = row.taxonomyTypeToken.trim().toTokenOrNull<TAXONOMY_TYPE>()
        if (taxonomyTypeToken == null) {
            return CategoryValidationOutcome.Invalid(
                reason = "Missing or malformed taxonomy_type_token: '${row.taxonomyTypeToken}'",
                rawRow = row,
            )
        }

        val taxCode = row.taxCode.trim()
        if (taxCode.isEmpty()) {
            return CategoryValidationOutcome.Invalid(
                reason = "Missing TaxCode for ${row.taxonomyTypeToken}",
                rawRow = row,
            )
        }

        if (!AVATAX_CODE_PATTERN.matches(taxCode)) {
            return CategoryValidationOutcome.Invalid(
                reason = "Invalid tax code format '$taxCode' for ${row.taxonomyTypeToken}",
                rawRow = row,
            )
        }

        return CategoryValidationOutcome.Valid(
            taxonomyTypeToken = taxonomyTypeToken,
            avalaraTaxCode = taxCode,
        )
    }

    fun validateProductOptionBatch(
        rows: List<AmtccProductOptionResultRow>,
    ): ProductOptionValidationBatchResult {
        val valid = mutableListOf<ProductOptionValidationOutcome.Valid>()
        val invalid = mutableListOf<ProductOptionValidationOutcome.Invalid>()

        for (row in rows) {
            when (val outcome = validateProductOptionRow(row)) {
                is ProductOptionValidationOutcome.Valid -> valid.add(outcome)
                is ProductOptionValidationOutcome.Invalid -> invalid.add(outcome)
            }
        }

        if (invalid.isNotEmpty()) {
            logger.warn(
                message = "AMTCC invalid product option rows",
                metadata = mapOf("rows" to invalid),
            )
        }

        AmtccValidationMetric.record(
            valid.size.toLong(),
            AmtccValidationMetric.Labels.FILE_TYPE withValue FileType.PRODUCT_OPTION,
            AmtccValidationMetric.Labels.OUTCOME withValue Outcome.VALID,
        )
        AmtccValidationMetric.record(
            invalid.size.toLong(),
            AmtccValidationMetric.Labels.FILE_TYPE withValue FileType.PRODUCT_OPTION,
            AmtccValidationMetric.Labels.OUTCOME withValue Outcome.INVALID,
        )

        return ProductOptionValidationBatchResult(valid = valid, invalid = invalid)
    }

    fun validateCategoryBatch(
        rows: List<AmtccCategoryResultRow>,
    ): CategoryValidationBatchResult {
        val valid = mutableListOf<CategoryValidationOutcome.Valid>()
        val invalid = mutableListOf<CategoryValidationOutcome.Invalid>()

        for (row in rows) {
            when (val outcome = validateCategoryRow(row)) {
                is CategoryValidationOutcome.Valid -> valid.add(outcome)
                is CategoryValidationOutcome.Invalid -> invalid.add(outcome)
            }
        }

        if (invalid.isNotEmpty()) {
            logger.warn(
                message = "AMTCC invalid category rows",
                metadata = mapOf("rows" to invalid),
            )
        }

        AmtccValidationMetric.record(
            valid.size.toLong(),
            AmtccValidationMetric.Labels.FILE_TYPE withValue FileType.CATEGORY,
            AmtccValidationMetric.Labels.OUTCOME withValue Outcome.VALID,
        )
        AmtccValidationMetric.record(
            invalid.size.toLong(),
            AmtccValidationMetric.Labels.FILE_TYPE withValue FileType.CATEGORY,
            AmtccValidationMetric.Labels.OUTCOME withValue Outcome.INVALID,
        )

        return CategoryValidationBatchResult(valid = valid, invalid = invalid)
    }
}

sealed interface ProductOptionValidationOutcome {
    data class Valid(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val avalaraTaxCode: String,
    ) : ProductOptionValidationOutcome

    data class Invalid(
        val reason: String,
        val rawRow: AmtccProductOptionResultRow,
    ) : ProductOptionValidationOutcome
}

sealed interface CategoryValidationOutcome {
    data class Valid(
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        val avalaraTaxCode: String,
    ) : CategoryValidationOutcome

    data class Invalid(
        val reason: String,
        val rawRow: AmtccCategoryResultRow,
    ) : CategoryValidationOutcome
}

data class ProductOptionValidationBatchResult(
    val valid: List<ProductOptionValidationOutcome.Valid>,
    val invalid: List<ProductOptionValidationOutcome.Invalid>,
) {
    val totalCount: Int get() = valid.size + invalid.size
}

data class CategoryValidationBatchResult(
    val valid: List<CategoryValidationOutcome.Valid>,
    val invalid: List<CategoryValidationOutcome.Invalid>,
) {
    val totalCount: Int get() = valid.size + invalid.size
}

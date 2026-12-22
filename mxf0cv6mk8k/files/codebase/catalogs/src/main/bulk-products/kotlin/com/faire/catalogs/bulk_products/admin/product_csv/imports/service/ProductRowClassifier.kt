package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType
import com.faire.csv.CsvResult
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.RowClassification
import com.faire.csv.rows.RowClassifier
import com.faire.proto.data.ProductCsvError

internal object ProductRowClassifier : RowClassifier<ProductRowParseData, ProductCsvError> {
    override fun classify(
        parsedRow: ParsedRow<ProductRowParseData>,
    ): CsvResult<RowClassification<ProductRowParseData>, ProductCsvError> {
        val token = parsedRow.data.token
        if (token != null) {
            return when {
                token.isTokenOf(TokenType.PRODUCT) -> CsvResult.Success(
                    ProductRowClassification(parsedRow),
                )
                token.isTokenOf(TokenType.PRODUCT_OPTION) -> CsvResult.Success(
                    ProductOptionRowClassification(parsedRow),
                )
                else -> CsvResult.Failure(
                    Errors.classificationError(parsedRow.number, "invalid token \"$token\""),
                )
            }
        }

        val hasProductOnlyFields = hasRequiredProductFields(parsedRow)
        val hasOptionOnlyFields = hasRequiredOptionFields(parsedRow)
        if (hasProductOnlyFields && !hasOptionOnlyFields) {
            return CsvResult.Success(
                ProductRowClassification(parsedRow),
            )
        } else if (hasOptionOnlyFields && !hasProductOnlyFields) {
            return CsvResult.Success(
                ProductOptionRowClassification(parsedRow),
            )
        }

        return if (hasProductOnlyFields && hasOptionOnlyFields) {
            CsvResult.Failure(
                Errors.classificationError(parsedRow.number, "has product and option fields"),
            )
        } else {
            CsvResult.Failure(
                Errors.classificationError(parsedRow.number, "missing required fields"),
            )
        }
    }

    private fun hasRequiredProductFields(parsedRow: ParsedRow<ProductRowParseData>): Boolean {
        val data = parsedRow.data
        return data.name != null || data.unitMultiplier != null
    }

    private fun hasRequiredOptionFields(parsedRow: ParsedRow<ProductRowParseData>): Boolean {
        return parsedRow.data.option1Value != null
    }
}

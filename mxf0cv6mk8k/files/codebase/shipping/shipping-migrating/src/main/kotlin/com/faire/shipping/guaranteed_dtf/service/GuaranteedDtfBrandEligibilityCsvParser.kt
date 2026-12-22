package com.faire.shipping.guaranteed_dtf.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.csv.CsvResult
import com.faire.csv.columns.Cardinality
import com.faire.csv.columns.ColumnMapping
import com.faire.csv.columns.ColumnType
import com.faire.csv.parsers.CsvParser
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.csv.rows.RowParser

/**
 * Expected format: brand_token,eligible_for_upfront_dtf
 */
internal enum class GuaranteedDtfBrandEligibilityColumnType(
    override val headerName: String,
    override val headerDescription: String,
    override val cardinality: Cardinality,
) : ColumnType {
    BRAND_TOKEN(
        headerName = "brand_token",
        headerDescription = "Brand token for guaranteed DTF eligibility",
        cardinality = Cardinality.ONE,
    ),
    ELIGIBLE_FOR_UPFRONT_DTF(
        headerName = "eligible_for_upfront_dtf",
        headerDescription = "Whether brand is eligible for upfront duties, taxes, and fees",
        cardinality = Cardinality.ONE,
    ),
}

data class GuaranteedDtfBrandEligibilityData(
    val brandToken: Token<BRAND>,
    val eligibleForUpfrontDtf: Boolean,
)

/**
 * Parser for guaranteed DTF brand eligibility CSV files.
 * Reads weekly eligibility updates uploaded by DS ETL to S3.
 */
internal class GuaranteedDtfBrandEligibilityCsvParser(
    rowSequence: Sequence<Row>,
) : CsvParser<GuaranteedDtfBrandEligibilityData, String>(rowSequence) {
    override fun createColumnMapping(
        headerRow: Row,
    ): ColumnMapping<String> =
        object : ColumnMapping<String>(
            columnTypes = GuaranteedDtfBrandEligibilityColumnType.entries.toTypedArray(),
            requiredColumnTypes = GuaranteedDtfBrandEligibilityColumnType.entries.toSet(),
            headerRow = headerRow,
        ) {
            override fun getUnmappedColumnErrors(): List<String> = listOf()

            override fun getDuplicateColumnErrors(): List<String> {
                return duplicateColumns.map { "${it.name} is duplicated" }
            }

            override fun getMissingRequiredColumnErrors(): List<String> {
                return missingRequiredColumns.map { "${it.headerName} is required and missing" }
            }
        }

    override fun createRowParser(
        columnMapping: ColumnMapping<String>,
    ): RowParser<GuaranteedDtfBrandEligibilityData, List<String>> =
        object : RowParser<GuaranteedDtfBrandEligibilityData, List<String>> {
            override fun parseRow(row: Row): CsvResult<ParsedRow<GuaranteedDtfBrandEligibilityData>, List<String>> {
                val brandTokenColumn = columnMapping.getSingleColumn(
                    GuaranteedDtfBrandEligibilityColumnType.BRAND_TOKEN,
                ) ?: return CsvResult.Failure(listOf("brand_token column is missing at line ${row.number}"))

                val eligibleForUpfrontDtfColumn = columnMapping.getSingleColumn(
                    GuaranteedDtfBrandEligibilityColumnType.ELIGIBLE_FOR_UPFRONT_DTF,
                ) ?: return CsvResult.Failure(listOf("eligible_for_upfront_dtf column is missing at line ${row.number}"))

                // Parse and validate brand_token
                val brandTokenStr = row.getCell(brandTokenColumn)
                if (brandTokenStr.isNullOrBlank()) {
                    return CsvResult.Failure(listOf("brand_token is blank at line ${row.number}"))
                }

                val brandToken = try {
                    brandTokenStr.toToken<BRAND>()
                } catch (e: Exception) {
                    return CsvResult.Failure(
                        listOf("brand_token is invalid format at line ${row.number}: '$brandTokenStr'"),
                    )
                }

                val eligibleForUpfrontDtfStr = row.getCell(eligibleForUpfrontDtfColumn)
                if (eligibleForUpfrontDtfStr.isNullOrBlank()) {
                    return CsvResult.Failure(listOf("eligible_for_upfront_dtf is blank at line ${row.number}"))
                }

                val eligibleForUpfrontDtf = when (eligibleForUpfrontDtfStr.lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> return CsvResult.Failure(
                        listOf(
                            "eligible_for_upfront_dtf must be 'true' or 'false' at line ${row.number}, " +
                                "got: '$eligibleForUpfrontDtfStr'",
                        ),
                    )
                }

                return CsvResult.Success(
                    ParsedRow(
                        row = row,
                        data = GuaranteedDtfBrandEligibilityData(
                            brandToken = brandToken,
                            eligibleForUpfrontDtf = eligibleForUpfrontDtf,
                        ),
                    ),
                )
            }
        }
}

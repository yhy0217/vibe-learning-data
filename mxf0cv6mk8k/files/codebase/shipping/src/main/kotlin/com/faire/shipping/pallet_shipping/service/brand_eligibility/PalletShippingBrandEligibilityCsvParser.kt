package com.faire.shipping.pallet_shipping.service.brand_eligibility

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

/** Expected format: brand_token,eligible_for_pallet_shipping */
internal enum class PalletShippingBrandEligibilityColumnType(
    override val headerName: String,
    override val headerDescription: String,
    override val cardinality: Cardinality,
) : ColumnType {
    BRAND_TOKEN(
        headerName = "brand_token",
        headerDescription = "Brand token for pallet shipping eligibility",
        cardinality = Cardinality.ONE,
    ),
    ELIGIBLE_FOR_PALLET_SHIPPING(
        headerName = "eligible_for_pallet_shipping",
        headerDescription = "Whether the brand is eligible for pallet shipping",
        cardinality = Cardinality.ONE,
    ),
}

internal data class PalletShippingBrandEligibilityData(
    val brandToken: Token<BRAND>,
    val eligibleForPalletShipping: Boolean,
)

internal class PalletShippingBrandEligibilityCsvParser(
    rowSequence: Sequence<Row>,
) : CsvParser<PalletShippingBrandEligibilityData, String>(rowSequence) {
    override fun createColumnMapping(
        headerRow: Row,
    ): ColumnMapping<String> {
        return object : ColumnMapping<String>(
            columnTypes = PalletShippingBrandEligibilityColumnType.entries.toTypedArray(),
            requiredColumnTypes = PalletShippingBrandEligibilityColumnType.entries.toSet(),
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
    }

    override fun createRowParser(
        columnMapping: ColumnMapping<String>,
    ): RowParser<PalletShippingBrandEligibilityData, List<String>> {
        return object : RowParser<PalletShippingBrandEligibilityData, List<String>> {
            override fun parseRow(
                row: Row,
            ): CsvResult<ParsedRow<PalletShippingBrandEligibilityData>, List<String>> {
                val brandTokenColumn = columnMapping.getSingleColumn(
                    PalletShippingBrandEligibilityColumnType.BRAND_TOKEN,
                ) ?: return CsvResult.Failure(listOf("brand_token column is missing at line ${row.number}"))
                val eligibleColumn = columnMapping.getSingleColumn(
                    PalletShippingBrandEligibilityColumnType.ELIGIBLE_FOR_PALLET_SHIPPING,
                ) ?: return CsvResult.Failure(
                    listOf("eligible_for_pallet_shipping column is missing at line ${row.number}"),
                )

                val brandTokenStr = row.getCell(brandTokenColumn)
                if (brandTokenStr.isNullOrBlank()) {
                    return CsvResult.Failure(listOf("brand_token is blank at line ${row.number}"))
                }
                val brandToken = try {
                    brandTokenStr.toToken<BRAND>()
                } catch (e: IllegalArgumentException) {
                    return CsvResult.Failure(
                        listOf("brand_token is invalid format at line ${row.number}: '$brandTokenStr' (${e.message})"),
                    )
                }

                val eligibleStr = row.getCell(eligibleColumn)
                if (eligibleStr.isNullOrBlank()) {
                    return CsvResult.Failure(listOf("eligible_for_pallet_shipping is blank at line ${row.number}"))
                }
                val eligible = when (eligibleStr.trim().lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> return CsvResult.Failure(
                        listOf(
                            "eligible_for_pallet_shipping must be 'true' or 'false' at line ${row.number}, " +
                                "got: '$eligibleStr'",
                        ),
                    )
                }

                return CsvResult.Success(
                    ParsedRow(
                        row = row,
                        data = PalletShippingBrandEligibilityData(
                            brandToken = brandToken,
                            eligibleForPalletShipping = eligible,
                        ),
                    ),
                )
            }
        }
    }
}

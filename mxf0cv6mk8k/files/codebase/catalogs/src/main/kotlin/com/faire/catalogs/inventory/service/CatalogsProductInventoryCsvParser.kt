package com.faire.catalogs.inventory.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.catalogs.inventory.api.ProductOptionTokenFetcher
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldMapping
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.BRAND_CODE
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.ON_HAND_UNITS
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.MatchedRow
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.RowError
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.addIfNotNull
import com.faire.csv.columnIsNullOrEmpty
import com.opencsv.CSVReader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.InputStream

private val ON_HAND_UNITS_ALTERNATE_NAMES = setOf("stock", "inventory", "quantity", "qty", "on hand")

private enum class ParsedRowType {
    MATCHED,
    ERROR,
}

@Singleton
internal class CatalogsProductInventoryCsvParser @Inject constructor(
    private val productOptionTokenFetcher: ProductOptionTokenFetcher,
) {
    fun extractMappings(csvReader: CSVReader): GetProductInventoryCsvMappingResponse {
        val missingColumns = mutableListOf(
            BRAND_CODE,
            ON_HAND_UNITS,
        )
        val headers = csvReader.readNext() ?: throw badRequest("The provided CSV file is empty")

        val mappedFieldNames = MutableList<GetProductInventoryCsvMappingResponse.FieldName?>(headers.size) { null }

        // Pass 1: specific matchers so explicit headers (e.g. "On Hand Units") win over generic alternates.
        for ((index, headerName) in headers.withIndex()) {
            val matchesSku = headerName.contains("sku", ignoreCase = true)

            // Match "units_on_hand", "units-on-hand", "on hand units" etc.
            val matchesOnHandUnits = headerName.contains("units", ignoreCase = true) &&
                headerName.contains("on(\\s|-|_)hand".toRegex(RegexOption.IGNORE_CASE))

            // Matches "units" exactly
            val matchesUnits = headerName.equals("units", ignoreCase = true)

            when {
                missingColumns.contains(BRAND_CODE) && matchesSku -> {
                    missingColumns.remove(BRAND_CODE)
                    mappedFieldNames[index] = BRAND_CODE
                }
                missingColumns.contains(ON_HAND_UNITS) && matchesOnHandUnits -> {
                    missingColumns.remove(ON_HAND_UNITS)
                    mappedFieldNames[index] = ON_HAND_UNITS
                }
                missingColumns.contains(ON_HAND_UNITS) && matchesUnits -> {
                    missingColumns.remove(ON_HAND_UNITS)
                    mappedFieldNames[index] = ON_HAND_UNITS
                }
            }
        }

        // Pass 2: alternate names only when no specific on-hand-units column was found.
        if (missingColumns.contains(ON_HAND_UNITS)) {
            for ((index, headerName) in headers.withIndex()) {
                if (mappedFieldNames[index] != null) continue

                val matchesOnHandUnitsAlternateName = headerName.trim().lowercase() in ON_HAND_UNITS_ALTERNATE_NAMES
                if (matchesOnHandUnitsAlternateName) {
                    missingColumns.remove(ON_HAND_UNITS)
                    mappedFieldNames[index] = ON_HAND_UNITS
                    break
                }
            }
        }

        val examplesPerColumn = getExamplesPerColumn(csvReader, headers.size)
        val fieldMappings = headers.mapIndexed { index, headerName ->
            FieldMapping(
                suppliedFieldName = headerName,
                mappedFieldName = mappedFieldNames[index],
                columnIndex = index,
                examples = examplesPerColumn[index],
            )
        }

        return GetProductInventoryCsvMappingResponse(
            fieldMappings = fieldMappings,
            missingColumns = missingColumns,
        )
    }

    private fun getExamplesPerColumn(
        csvReader: CSVReader,
        numHeaders: Int,
        maxExamples: Int = 5,
    ): List<MutableList<String>> {
        val examplesPerColumn = (1..numHeaders).map { mutableListOf<String>() }

        var columnsWithEnoughExamplesCount = 0
        var line = csvReader.readNext()
        while (line != null && columnsWithEnoughExamplesCount < numHeaders) {
            for ((i, examples) in examplesPerColumn.withIndex()) {
                if (columnIsNullOrEmpty(line, i) || examples.size >= maxExamples) continue
                examples.add(line[i])
                if (examples.size == maxExamples) columnsWithEnoughExamplesCount++
            }
            line = csvReader.readNext()
        }

        return examplesPerColumn
    }

    fun extractRows(
        inputStream: InputStream,
        brandToken: Token<BRAND>,
        brandCodeIndex: Int,
        inventoryUnitsIndex: Int,
    ): ExtractedRowsResponse {
        val csvReader = CSVReader(inputStream.bufferedReader())
        csvReader.readNext() // Skip headers on first line

        requireRequest(brandCodeIndex >= 0) { "Index for sku should not be negative" }
        requireRequest(inventoryUnitsIndex >= 0) { "Index for on_hand_units should not be negative" }
        requireRequest(brandCodeIndex != inventoryUnitsIndex) { "Indices should be unique." }

        val rowInfo = mutableListOf<RowInfo>()

        var line = csvReader.readNext()
        while (line != null) {
            rowInfo.addIfNotNull(parseRowInfo(line, brandCodeIndex, inventoryUnitsIndex))
            line = csvReader.readNext()
        }

        val brandCodes = rowInfo.map { it.brandCode }.distinct()
        val brandCodeToProductOptionTokens = productOptionTokenFetcher.getTokensByBrandCodes(brandToken, brandCodes)

        return validateAndParseRows(rowInfo, brandCodeToProductOptionTokens)
    }

    private fun parseRowInfo(
        line: Array<String?>,
        brandCodeIndex: Int,
        inventoryUnitsIndex: Int,
    ): RowInfo? {
        if (columnIsNullOrEmpty(line, brandCodeIndex) || inventoryUnitsIndex !in line.indices) {
            return null
        }

        val brandCode = line[brandCodeIndex]!!.trim()
        val inventoryUnits = line[inventoryUnitsIndex]?.trim()

        return RowInfo(brandCode, inventoryUnits)
    }

    private fun validateAndParseRows(
        rowInfo: List<RowInfo>,
        brandCodeToProductOptionTokens: Map<String, List<Token<PRODUCT_OPTION>>>,
    ): ExtractedRowsResponse {
        val matchedRows = mutableListOf<MatchedRow>()
        val rowErrors = mutableListOf<RowError>()
        val brandCodesToRowType = mutableMapOf<String, ParsedRowType>()

        for (row in rowInfo) {
            val brandCode = row.brandCode
            val onHandInventoryUnitsString = row.onHandInventoryUnits
            val onHandInventoryUnits = row.onHandInventoryUnits?.toIntOrNull()
            val productOptionTokens = brandCodeToProductOptionTokens[brandCode]

            when {
                brandCodesToRowType[brandCode] == ParsedRowType.ERROR -> {
                }
                brandCodesToRowType[brandCode] == ParsedRowType.MATCHED -> {
                    rowErrors.add(
                        RowError(
                            brandCode = brandCode,
                            error = RowError.ErrorType.DUPLICATE_SKU_IN_ROW,
                        ),
                    )
                    brandCodesToRowType[brandCode] = ParsedRowType.ERROR
                }
                productOptionTokens == null -> {
                    rowErrors.add(
                        RowError(
                            brandCode = brandCode,
                            error = RowError.ErrorType.NO_MATCH,
                        ),
                    )
                    brandCodesToRowType[brandCode] = ParsedRowType.ERROR
                }
                productOptionTokens.size > 1 -> {
                    rowErrors.add(
                        RowError(
                            brandCode = brandCode,
                            error = RowError.ErrorType.DUPLICATE_EXISTING_SKU,
                        ),
                    )
                    brandCodesToRowType[brandCode] = ParsedRowType.ERROR
                }
                // Error if on hand units is non-null and not a valid number
                !onHandInventoryUnitsString.isNullOrBlank() && onHandInventoryUnits == null -> {
                    rowErrors.add(
                        RowError(
                            brandCode = brandCode,
                            error = RowError.ErrorType.INVALID_UNITS,
                        ),
                    )
                    brandCodesToRowType[brandCode] = ParsedRowType.ERROR
                }
                else -> {
                    matchedRows.add(
                        MatchedRow(
                            productOptionToken = productOptionTokens.single().toString(),
                            brandCode = brandCode,
                            onHandUnits = onHandInventoryUnits,
                        ),
                    )
                    brandCodesToRowType[brandCode] = ParsedRowType.MATCHED
                }
            }
        }

        return ExtractedRowsResponse(
            matchedRows = matchedRows.filter { brandCodesToRowType[it.brandCode] == ParsedRowType.MATCHED },
            rowErrors = rowErrors.distinct(),
        )
    }

    class RowInfo(
        val brandCode: String,
        val onHandInventoryUnits: String? = null,
    )

    class ExtractedRowsResponse(
        val matchedRows: List<MatchedRow>,
        val rowErrors: List<RowError>,
    )
}

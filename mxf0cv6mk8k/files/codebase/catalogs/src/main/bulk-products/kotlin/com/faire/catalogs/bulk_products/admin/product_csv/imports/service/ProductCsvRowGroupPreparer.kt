package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParser
import com.faire.common.toList
import com.faire.csv.CsvResult
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.csv.rows.RowClassification
import com.faire.proto.data.ProductCsvError

internal object ProductCsvRowGroupPreparer {
    fun prepare(rows: List<Row>): PreparedRowGroups {
        val columnMapping = ProductColumnMapping(ProductColumnType.entries.toTypedArray(), rows.first())
        val unmappedColumnErrors = columnMapping.getUnmappedColumnErrors()

        val columnMappingErrors = listOf(
            columnMapping.getMissingRequiredColumnErrors(),
            columnMapping.getDuplicateColumnErrors(),
        ).filter { it.isNotEmpty() }
        if (columnMappingErrors.isNotEmpty()) {
            return PreparedRowGroups(unmappedColumnErrors, CsvResult.Failure(columnMappingErrors.flatten()))
        }

        val rowParser = ProductRowParser(columnMapping)
        val rowParseResults = rows.drop(1).map { rowParser.parseRow(it) }
        val rowParseFailures = rowParseResults
            .filterIsInstance<CsvResult.Failure<ProductRowGroup, List<ProductCsvError>>>()
        if (rowParseFailures.isNotEmpty()) {
            return PreparedRowGroups(unmappedColumnErrors, CsvResult.Failure(rowParseFailures.flatMap { it.error }))
        }

        val classificationResults = classifyRows(rowParseResults)
        val classificationErrors = classificationResults
            .filterIsInstance<CsvResult.Failure<ProductRowGroup, ProductCsvError>>()
        if (classificationErrors.isNotEmpty()) {
            return PreparedRowGroups(unmappedColumnErrors, CsvResult.Failure(classificationErrors.map { it.error }))
        }

        val classifiedRows = classificationResults.asSequence()
            .filterIsInstance<CsvResult.Success<RowClassification<ProductRowParseData>, *>>()
        val productRowGroups = ProductRowGroupIterator(classifiedRows.iterator()).toList()

        val validationErrors = validateGroups(productRowGroups, columnMapping)
        if (validationErrors.isNotEmpty()) {
            return PreparedRowGroups(unmappedColumnErrors, CsvResult.Failure(validationErrors))
        }

        return PreparedRowGroups(unmappedColumnErrors, CsvResult.Success(productRowGroups))
    }

    private fun classifyRows(
        parseResults: List<CsvResult<ParsedRow<ProductRowParseData>, List<ProductCsvError>>>,
    ): List<CsvResult<RowClassification<ProductRowParseData>, ProductCsvError>> {
        return parseResults.asSequence()
            .filterIsInstance<CsvResult.Success<ParsedRow<ProductRowParseData>, *>>()
            .map { it.value }
            .map { ProductRowClassifier.classify(it) }
            .toList()
    }

    private fun validateGroups(
        productRowGroups: List<ProductRowGroup>,
        columnMapping: ProductColumnMapping,
    ): List<ProductCsvError> {
        val failures = mutableListOf<ProductCsvError>()
        for (optionGroup in productRowGroups) {
            val validator = ProductRowGroupValidator(optionGroup, columnMapping)
            validator.validate()
            failures.addAll(validator.getErrors())
        }
        return failures
    }

    internal data class PreparedRowGroups(
        val unmappedColumnErrors: List<ProductCsvError>,
        val rowGroups: CsvResult<List<ProductRowGroup>, List<ProductCsvError>>,
    )
}

package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvImportJobStatus

internal class ErrorReportWriter(
    private val status: ProductCsvImportJobStatus,
) {
    fun write(): String {
        return getSections()
            .asSequence()
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
    }

    private fun getSections(): List<String> {
        val errors = getSortedErrors()
        val (rowErrors, genericErrors) = errors.partition { it.rowNumber != null }
        return listOf(
            writeErrorSection(genericErrors),
            writeErrorSection(rowErrors),
        )
    }

    private fun writeErrorSection(errors: List<ProductCsvError>): String {
        return errors.joinToString("\n") { writeError(it) }
    }

    private fun writeError(error: ProductCsvError): CharSequence {
        val rowNumber = error.rowNumber
        return if (rowNumber == null) {
            writeGenericError(error)
        } else {
            writeRowError(rowNumber, error)
        }
    }

    private fun writeGenericError(error: ProductCsvError): CharSequence {
        return error.description!!
    }

    private fun writeRowError(rowNumber: Long, error: ProductCsvError): CharSequence {
        return "Row $rowNumber: ${error.description}"
    }

    private fun getSortedErrors(): List<ProductCsvError> {
        return status.errors.sortedBy { it.rowNumber }
    }
}

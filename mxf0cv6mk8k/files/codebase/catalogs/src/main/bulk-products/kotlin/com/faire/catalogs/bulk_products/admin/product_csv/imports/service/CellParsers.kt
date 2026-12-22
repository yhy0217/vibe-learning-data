package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.address.Country
import com.faire.catalogs.bulk_products.admin.product_csv.service.Constants.PRODUCT_CSV_DATE_FORMAT
import com.faire.common.Money
import com.faire.common.removeAllWhitespaces
import com.faire.common.trimExtraWhitespaces
import com.faire.csv.CsvResult
import com.faire.product.ApparelAttributes
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.joda.time.DateTime
import org.joda.time.format.DateTimeFormat

internal fun parseStringCell(cell: String): CsvResult.Success<String, String> = CsvResult.Success<String, String>(cell)

internal fun parseMoneyCell(cell: String): CsvResult<Long, String> = when (val amount = Money.toCents(cell)) {
    null -> CsvResult.Failure("please use MONEY format")
    else -> CsvResult.Success(amount)
}

internal fun parseIntegerCell(cell: String): CsvResult<Long, String> = when (val amount = cell.toLongOrNull()) {
    null -> CsvResult.Failure("please use INTEGER format")
    else -> CsvResult.Success(amount)
}

internal fun parseDecimalCell(cell: String): CsvResult<Double, String> = when (val amount = cell.toDoubleOrNull()) {
    null -> CsvResult.Failure("please use DECIMAL format")
    else -> CsvResult.Success(amount)
}

internal fun parseBooleanCell(cell: String): CsvResult<Boolean, String> = when (cell.lowercase()) {
    "true" -> CsvResult.Success(true)
    "false" -> CsvResult.Success(false)
    else -> CsvResult.Failure("please use BOOLEAN format")
}

internal fun parseHttpUrlCell(cell: String): CsvResult<HttpUrl, String> = when (val httpUrl = cell.toHttpUrlOrNull()) {
    null -> CsvResult.Failure("\"$cell\" is not a valid URL")
    else -> CsvResult.Success(httpUrl)
}

internal fun parseDateTimeCell(cell: String): CsvResult<DateTime, String> = try {
    CsvResult.Success(DateTime.parse(cell, DateTimeFormat.forPattern(PRODUCT_CSV_DATE_FORMAT)))
} catch (e: IllegalArgumentException) {
    CsvResult.Failure("please use DATETIME format")
}

internal fun parseCareInstructionsCell(cell: String): CsvResult<String, String> {
    // Remove extra whitespace, lowercase and capitalize first letter
    val formattedCell = cell
        .trim()
        .trimExtraWhitespaces()
        .lowercase()
        .capitalize()
    return if (formattedCell in ApparelAttributes.CARE_INSTRUCTIONS_ENTRIES) {
        CsvResult.Success(formattedCell)
    } else {
        CsvResult.Failure("$cell is not a valid care instruction option")
    }
}

internal fun parseApparelSeasonCell(cell: String): CsvResult<String, String> {
    // Remove all whitespace, then lowercase, then split into words, capitalize each word, and rejoin
    val strippedCell = cell
        .removeAllWhitespaces()
        .lowercase()

    val formattedCell = if (cell.contains('/')) {
        // capitalize spring/summer or fall/winter
        strippedCell.split('/').joinToString("/") { it.capitalize() }
    } else {
        // capitalize resort or pre-fall or core
        strippedCell.split('-').joinToString("-") { it.capitalize() }
    }

    return if (formattedCell in ApparelAttributes.SEASON_ENTRIES) {
        CsvResult.Success(formattedCell)
    } else {
        CsvResult.Failure("$cell is not a valid season option")
    }
}

internal fun parseCountryCell(cell: String): CsvResult<String, String> {
    return if (Country.from(cell) != null) {
        CsvResult.Success(cell)
    } else {
        CsvResult.Failure("$cell is not a valid country")
    }
}

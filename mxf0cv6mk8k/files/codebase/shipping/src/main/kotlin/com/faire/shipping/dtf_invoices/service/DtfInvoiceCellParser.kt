package com.faire.shipping.dtf_invoices.service

import org.joda.time.LocalDate
import org.joda.time.format.DateTimeFormat

private val BASIC_DATE_PATTERN = Regex("^\\d{8}$")
private val ISO_DATE_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val BASIC_DATE_FORMAT = DateTimeFormat.forPattern("yyyyMMdd")
private val ISO_DATE_FORMAT = DateTimeFormat.forPattern("yyyy-MM-dd")

internal object DtfInvoiceCellParser {
    fun parseBasicDate(value: String): LocalDate? {
        if (!BASIC_DATE_PATTERN.matches(value)) {
            return null
        }
        return try {
            BASIC_DATE_FORMAT.parseLocalDate(value)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    fun parseIsoDate(value: String): LocalDate? {
        if (!ISO_DATE_PATTERN.matches(value)) {
            return null
        }
        return try {
            ISO_DATE_FORMAT.parseLocalDate(value)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

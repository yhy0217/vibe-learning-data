package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.service.InvalidOptionalCell
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.ProductOrderabilityValidDateTime
import com.faire.common.DateTimes
import com.faire.common.toDateTime
import com.faire.localization.StringTranslator
import com.faire.xlsx.sheets.XlsxFormat
import org.joda.time.DateTime
import org.joda.time.format.DateTimeFormat

internal object InvalidDateFieldsDraftFallback {
    private val DATE_FORMAT = DateTimeFormat.forPattern(XlsxFormat.DATE.formatString).withZoneUTC()

    fun apply(rows: List<ProductOrOptionDataRow>, stringTranslator: StringTranslator) {
        for (row in rows) {
            dropInvalidDateFields(row.productOrOptionData, stringTranslator)
        }
    }

    private fun dropInvalidDateFields(data: ProductOrOptionData, stringTranslator: StringTranslator) {
        val shipByEndHeader = stringTranslator.get("xlsx_bulk_uploader.ship_by_end_header")
        val orderByHeader = stringTranslator.get("xlsx_bulk_uploader.order_by_header")
        val restockHeader = stringTranslator.get("xlsx_bulk_uploader.restock_date_header")

        if (shipByEndIsInvalid(data)) {
            dropDate(
                data = data,
                identifier = SHIP_BY_END_DATE,
                displayName = shipByEndHeader,
                currentValue = data.shipByEndDate,
                restoreValue = existingShipByEndDate(data),
                assign = { data.shipByEndDate = it },
                stillInvalid = { shipByEndIsInvalid(data) },
            )
        }
        if (orderByIsInvalid(data)) {
            dropDate(
                data = data,
                identifier = ORDER_BY_DATE,
                displayName = orderByHeader,
                currentValue = data.orderByDate,
                restoreValue = existingOrderByDate(data),
                assign = { data.orderByDate = it },
                stillInvalid = { orderByIsInvalid(data) },
            )
        }
        if (restockIsInvalid(data)) {
            dropDate(
                data = data,
                identifier = RESTOCK_DATE,
                displayName = restockHeader,
                currentValue = data.restockDate,
                restoreValue = existingRestockDate(data),
                assign = { data.restockDate = it },
                stillInvalid = { restockIsInvalid(data) },
            )
        }
    }

    private fun shipByEndIsInvalid(data: ProductOrOptionData): Boolean {
        if (!ProductOrderabilityValidDateTime.isValidTimestamp(data.shipByEndDate)) {
            return true
        }
        if (data.shipByStartDate == null && data.shipByEndDate != null) {
            return true
        }
        return data.shipByStartDate != null &&
            data.shipByEndDate != null &&
            data.shipByEndDate!!.isBefore(data.shipByStartDate)
    }

    private fun orderByIsInvalid(data: ProductOrOptionData): Boolean {
        if (!ProductOrderabilityValidDateTime.isValidTimestamp(data.orderByDate)) {
            return true
        }
        return data.shipByStartDate != null &&
            data.orderByDate != null &&
            data.shipByStartDate!!.isBefore(data.orderByDate)
    }

    private fun restockIsInvalid(data: ProductOrOptionData): Boolean {
        if (!ProductOrderabilityValidDateTime.isValidTimestamp(data.restockDate)) {
            return true
        }
        return data.restockDate != null && data.status == ProductOrOptionStatus.UNPUBLISHED
    }

    private fun dropDate(
        data: ProductOrOptionData,
        identifier: ProductColumnIdentifier,
        displayName: String,
        currentValue: DateTime?,
        restoreValue: DateTime?,
        assign: (DateTime?) -> Unit,
        stillInvalid: () -> Boolean,
    ) {
        if (data.invalidOptionalCells.any { it.columnIdentifier == identifier }) {
            return
        }
        assign(if (data.existingProduct != null) restoreValue else null)
        if (stillInvalid()) {
            assign(null)
        }
        data.invalidOptionalCells = data.invalidOptionalCells + InvalidOptionalCell(
            columnIdentifier = identifier,
            columnDisplayName = displayName,
            value = formatDate(currentValue),
        )
    }

    private fun existingShipByEndDate(data: ProductOrOptionData): DateTime? {
        val option = data.getExistingOption() ?: return null
        val shipByStartDate = option.expectedShipDate?.let { DateTimes.fromMillis(it) }
        return option.expectedShipWindowDays?.let { shipByStartDate?.plusDays(it.toInt()) }
    }

    private fun existingOrderByDate(data: ProductOrOptionData): DateTime? {
        return data.getExistingOption()?.stopSellingAt?.let { DateTimes.fromMillis(it) }
    }

    private fun existingRestockDate(data: ProductOrOptionData): DateTime? {
        return data.getExistingOption()?.backorderedUntilDate?.toDateTime()
    }

    private fun formatDate(dateTime: DateTime?): String {
        return dateTime?.toString(DATE_FORMAT).orEmpty()
    }
}

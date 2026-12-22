package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE
import com.faire.service.ServiceException

internal enum class PublishOnlyCatalogCheck(
    val type: ProductValidationException.Type,
    val warningKey: String,
    val columnIdentifier: ProductColumnIdentifier?,
) {
    PRICE_RATIO(
        type = RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE,
        warningKey = "xlsx_bulk_uploader.warning.saved_as_draft_price_ratio",
        columnIdentifier = null,
    ),
    PAST_ORDER_BY_DATE(
        type = ORDER_BY_DATE_IS_IN_THE_PAST,
        warningKey = "xlsx_bulk_uploader.warning.saved_as_draft_past_order_by_date",
        columnIdentifier = ProductColumnIdentifier.ORDER_BY_DATE,
    ),
    MISSING_SHIP_DATE(
        type = PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE,
        warningKey = "xlsx_bulk_uploader.warning.saved_as_draft_missing_ship_date",
        columnIdentifier = ProductColumnIdentifier.SHIP_BY_START_DATE,
    ),
    ;

    fun warning(stringTranslator: StringTranslator): BulkImportError {
        return stringTranslator.getWarning(warningKey).copy(columnIdentifier = columnIdentifier?.name)
    }

    companion object {
        private val checksByServiceErrorCode = entries.associateBy { ProductValidationException(it.type).errorCode }

        fun forWriteFailure(throwable: Throwable): PublishOnlyCatalogCheck? {
            val serviceErrorCode = when (throwable) {
                is ServiceException -> throwable.errorCode
                is ApiException -> throwable.error.serviceErrorCode
                else -> null
            }
            return serviceErrorCode?.let(checksByServiceErrorCode::get)
        }
    }
}

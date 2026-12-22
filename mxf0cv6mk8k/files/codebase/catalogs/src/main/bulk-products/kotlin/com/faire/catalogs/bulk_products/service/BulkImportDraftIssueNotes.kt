package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.service.BulkImportDraftOrigin
import com.faire.catalogs.bulk_products.service.InvalidOptionalCell
import com.faire.catalogs.bulk_products.service.InvalidOptionalCells
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportIssue.Code
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_CASE_SIZE_NOT_ONE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_IMAGE_MATCHED
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_MISSING_IMAGE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_MISSING_PRICES
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_OPTION_MISMATCH
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_PAST_SHIP_DATE
import com.faire.xlsx.columns.ColumnIdentifier

internal object BulkImportDraftIssueNotes {
    const val CONVERSION_MISSING_IMAGE = "xlsx_bulk_uploader.warning.saved_as_draft_missing_image"
    const val REQUESTED_MISSING_IMAGE = "xlsx_bulk_uploader.warning.requested_draft_missing_image"
    const val CONVERSION_MATCHED_IMAGE = "xlsx_bulk_uploader.warning.saved_as_draft_image_matched"
    const val CONVERSION_MISSING_PRICES = "xlsx_bulk_uploader.warning.saved_as_draft_missing_prices"
    const val REQUESTED_MISSING_PRICES = "xlsx_bulk_uploader.warning.requested_draft_missing_prices"
    const val CONVERSION_OPTION_MISMATCH = "xlsx_bulk_uploader.warning.saved_as_draft_option_mismatch"
    const val REQUESTED_OPTION_MISMATCH = "xlsx_bulk_uploader.warning.requested_draft_option_mismatch"
    const val CONVERSION_CASE_SIZE = "xlsx_bulk_uploader.warning.saved_as_draft_case_size_not_one"
    const val REQUESTED_CASE_SIZE = "xlsx_bulk_uploader.warning.requested_draft_case_size_not_one"
    const val CONVERSION_PAST_SHIP_DATE = "xlsx_bulk_uploader.warning.saved_as_draft_past_ship_date"
    const val REQUESTED_PAST_SHIP_DATE = "xlsx_bulk_uploader.warning.requested_draft_past_ship_date"
    const val CONVERSION_PREPACK_NOT_SAVED = "xlsx_bulk_uploader.warning.saved_as_draft_prepack_not_saved"
    const val REQUESTED_PREPACK_NOT_SAVED = "xlsx_bulk_uploader.warning.requested_draft_prepack_not_saved"
    const val CONVERSION_INVALID_VALUE = "xlsx_bulk_uploader.warning.saved_as_draft_invalid_value"
    const val REQUESTED_INVALID_VALUE = "xlsx_bulk_uploader.warning.requested_draft_invalid_value"
    const val EDIT_INVALID_VALUE = "xlsx_bulk_uploader.warning.kept_existing_invalid_value"
    const val CONVERSION_VALUE_TOO_LONG = "xlsx_bulk_uploader.warning.saved_as_draft_value_too_long"
    const val REQUESTED_VALUE_TOO_LONG = "xlsx_bulk_uploader.warning.requested_draft_value_too_long"
    const val EDIT_VALUE_TOO_LONG = "xlsx_bulk_uploader.warning.kept_existing_value_too_long"
    const val EDIT_CASE_SIZE = "xlsx_bulk_uploader.warning.kept_existing_case_size_not_one"
    const val EDIT_OPTION_NAME = "xlsx_bulk_uploader.warning.kept_existing_option_name"
    const val EDIT_OPTION_VALUE = "xlsx_bulk_uploader.warning.kept_existing_option_value"

    fun messageKey(
        productOrOptionDataList: List<ProductOrOptionData>,
        requestedKey: String,
        conversionKey: String,
    ): String {
        return if (BulkImportDraftOrigin.isRequested(productOrOptionDataList)) requestedKey else conversionKey
    }

    fun warning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
        requestedKey: String,
        conversionKey: String,
        code: Code,
    ): BulkImportError {
        return stringTranslator.getWarning(
            messageKey(productOrOptionDataList, requestedKey, conversionKey),
        ).copy(code = code)
    }

    fun missingImageWarning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
    ): BulkImportError {
        return warning(
            stringTranslator,
            productOrOptionDataList,
            REQUESTED_MISSING_IMAGE,
            CONVERSION_MISSING_IMAGE,
            DRAFT_MISSING_IMAGE,
        )
    }

    /**
     * Has no requested variant because a brand can't ask for this Draft: it comes only from the matcher's
     * configuration. The note carries no column so the frontend shows it as an image issue.
     */
    fun matchedImageWarning(stringTranslator: StringTranslator): BulkImportError {
        return stringTranslator.getWarning(CONVERSION_MATCHED_IMAGE).copy(code = DRAFT_IMAGE_MATCHED)
    }

    fun missingPricesWarning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
    ): BulkImportError {
        return warning(
            stringTranslator,
            productOrOptionDataList,
            REQUESTED_MISSING_PRICES,
            CONVERSION_MISSING_PRICES,
            DRAFT_MISSING_PRICES,
        )
    }

    fun optionMismatchWarning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
    ): BulkImportError {
        return warning(
            stringTranslator,
            productOrOptionDataList,
            REQUESTED_OPTION_MISMATCH,
            CONVERSION_OPTION_MISMATCH,
            DRAFT_OPTION_MISMATCH,
        )
    }

    fun pastShipDateWarning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
    ): BulkImportError {
        return warning(
            stringTranslator,
            productOrOptionDataList,
            REQUESTED_PAST_SHIP_DATE,
            CONVERSION_PAST_SHIP_DATE,
            DRAFT_PAST_SHIP_DATE,
        )
    }

    fun invalidValueWarning(
        stringTranslator: StringTranslator,
        key: String,
        invalidCell: InvalidOptionalCell,
    ): BulkImportError {
        return stringTranslator.getWarning(
            key,
            mapOf("value" to invalidCell.value, "column" to invalidCell.columnDisplayName),
        ).copy(
            code = InvalidOptionalCells.issueCode(invalidCell.columnIdentifier),
            columnIdentifier = invalidCell.columnIdentifier.toString(),
        )
    }

    fun caseSizeWarning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
        caseQuantity: Int,
    ): BulkImportError {
        val isRequested = BulkImportDraftOrigin.isRequested(productOrOptionDataList)
        val warning = if (isRequested) {
            stringTranslator.getWarning(REQUESTED_CASE_SIZE, mapOf("caseSize" to caseQuantity))
        } else {
            stringTranslator.getWarning(CONVERSION_CASE_SIZE, caseQuantity)
        }
        return warning.copy(code = DRAFT_CASE_SIZE_NOT_ONE)
    }

    fun caseSizeKeptExistingWarning(stringTranslator: StringTranslator, caseQuantity: Int): BulkImportError {
        return stringTranslator.getWarning(EDIT_CASE_SIZE, mapOf("caseSize" to caseQuantity))
            .copy(columnIdentifier = ProductColumnIdentifier.CASE_QUANTITY.toString())
    }

    fun optionNameKeptExistingWarning(
        stringTranslator: StringTranslator,
        nameColumn: ColumnIdentifier,
        nameHeaderKey: String,
        optionName: String,
    ): BulkImportError {
        return stringTranslator.getWarning(
            EDIT_OPTION_NAME,
            mapOf("columnName" to stringTranslator.get(nameHeaderKey), "optionName" to optionName),
        ).copy(columnIdentifier = nameColumn.toString())
    }

    fun optionValueKeptExistingWarning(
        stringTranslator: StringTranslator,
        ignoredColumn: ColumnIdentifier,
        ignoredHeaderKey: String,
        emptyHeaderKey: String,
        ignoredValue: String,
    ): BulkImportError {
        return stringTranslator.getWarning(
            EDIT_OPTION_VALUE,
            mapOf(
                "value" to ignoredValue,
                "columnName" to stringTranslator.get(ignoredHeaderKey),
                "emptyColumnName" to stringTranslator.get(emptyHeaderKey),
            ),
        ).copy(columnIdentifier = ignoredColumn.toString())
    }

    fun prepackNotSavedWarning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
        reason: String,
    ): BulkImportError {
        return stringTranslator.getWarning(
            messageKey(productOrOptionDataList, REQUESTED_PREPACK_NOT_SAVED, CONVERSION_PREPACK_NOT_SAVED),
            mapOf("reason" to reason),
        )
    }
}

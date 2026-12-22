package com.faire.catalogs.bulk_products.errors.service

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog.Companion.MAX_STATUS_MESSAGE_LENGTH
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.common.abbreviate
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.StringTranslator
import com.faire.xlsx.result.XlsxError
import org.jetbrains.annotations.PropertyKey

internal fun StringTranslator.getError(
    @PropertyKey(resourceBundle = "strings") key: String,
    vararg formatArgs: Any,
): BulkImportError = bulkImportError(key, get(ENGLISH, key, *formatArgs), get(key, *formatArgs), abbreviate = true)

internal fun StringTranslator.getError(
    @PropertyKey(resourceBundle = "strings") key: String,
    namedFormatArgs: Map<String, Any>,
): BulkImportError =
    bulkImportError(key, get(ENGLISH, key, namedFormatArgs), get(key, namedFormatArgs), abbreviate = true)

internal fun StringTranslator.getWarning(@PropertyKey(resourceBundle = "strings") key: String): BulkImportError =
    bulkImportError(key, get(ENGLISH, key), get(key), abbreviate = false)

internal fun StringTranslator.getWarning(
    @PropertyKey(resourceBundle = "strings") key: String,
    vararg formatArgs: Any,
): BulkImportError = bulkImportError(key, get(ENGLISH, key, *formatArgs), get(key, *formatArgs), abbreviate = false)

internal fun StringTranslator.getWarning(
    @PropertyKey(resourceBundle = "strings") key: String,
    namedFormatArgs: Map<String, Any>,
): BulkImportError =
    bulkImportError(key, get(ENGLISH, key, namedFormatArgs), get(key, namedFormatArgs), abbreviate = false)

private fun bulkImportError(
    key: String,
    englishMessage: String,
    localizedMessage: String,
    abbreviate: Boolean,
): BulkImportError {
    fun String.forStatus(): String = if (abbreviate) trimEnd().abbreviate(MAX_STATUS_MESSAGE_LENGTH) else this
    return BulkImportError(
        englishMessage = englishMessage.forStatus(),
        localizedMessage = localizedMessage.forStatus(),
        key = key,
        code = BulkImportIssueCodeInfo.codeForKey(key),
    )
}

internal fun StringTranslator.getError(
    override: SharedErrorKeyOverride,
    formatArgs: List<Any>,
    sheetArgValues: SheetArgValues,
): BulkImportError? {
    val sheetArg = override.sheetArg
    val sheetValues = if (sheetArg == null) listOf() else sheetArgValues.valuesFor(sheetArg) ?: return null
    val namedSheetArgs = sheetArg?.argNames.orEmpty().zip(sheetValues)
    return getError(override.bulkKey, (override.argNames.zip(formatArgs) + namedSheetArgs).toMap())
}

internal fun StringTranslator.getSharedKeyOverrideError(
    sharedKey: String,
    formatArgs: List<Any>,
    sheetArgValues: SheetArgValues = SheetArgValues { null },
): BulkImportError? =
    SharedErrorKeyOverride.forSharedKey(sharedKey, formatArgs)?.let { getError(it, formatArgs, sheetArgValues) }

internal fun StringTranslator.getServiceErrorCodeOverrideError(
    serviceErrorCode: String,
    sheetArgValues: SheetArgValues,
): BulkImportError? = SharedErrorKeyOverride.forServiceErrorCode(serviceErrorCode)?.let { override ->
    getError(override, override.serviceErrorCodeFormatArgs, sheetArgValues)
}

internal fun XlsxError.toBulkImportError(stringTranslator: StringTranslator): BulkImportError {
    return key?.let { stringTranslator.getSharedKeyOverrideError(it, formatArgs) } ?: BulkImportError(
        englishMessage = englishMessage,
        localizedMessage = localizedMessage,
        key = key,
        code = key?.let { BulkImportIssueCodeInfo.codeForKey(it) },
    )
}

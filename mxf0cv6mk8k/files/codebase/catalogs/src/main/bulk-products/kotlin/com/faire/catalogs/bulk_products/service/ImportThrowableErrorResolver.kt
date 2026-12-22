package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.errors.service.SheetArgValues
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getServiceErrorCodeOverrideError
import com.faire.catalogs.bulk_products.errors.service.getSharedKeyOverrideError
import com.faire.common.nullIfEmpty
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.service.ServiceException

internal object ImportThrowableErrorResolver {
    fun resolve(
        throwable: Throwable,
        stringTranslator: StringTranslator,
        sheetArgValues: SheetArgValues = SheetArgValues { null },
    ): BulkImportError? {
        return when (throwable) {
            is ImportException -> throwable.error
            is ApiException -> {
                val overrideError = throwable.error.serviceErrorCode?.let {
                    stringTranslator.getServiceErrorCodeOverrideError(it, sheetArgValues)
                }
                overrideError ?: throwable.message?.nullIfEmpty()?.let { message ->
                    CatalogsMessageErrorResolver.resolve(message, stringTranslator)
                        ?: throwable.error.serviceErrorCode
                            ?.let(BulkImportIssueCodeInfo::codeForServiceErrorCode)
                            ?.let { BulkImportError(englishMessage = message, localizedMessage = message, code = it) }
                        ?: stringTranslator.getError("xlsx_bulk_uploader.error.unexpected_catalogs_error")
                }
            }
            is ServiceException -> {
                throwable.localizedMessage?.let { message ->
                    val overrideError = stringTranslator.getSharedKeyOverrideError(
                        message.localizationKey,
                        message.formatArgs.toList(),
                        sheetArgValues,
                    ) ?: stringTranslator.getServiceErrorCodeOverrideError(throwable.errorCode, sheetArgValues)
                    if (overrideError != null) return@let overrideError
                    val englishMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        message.localizationKey,
                        *message.formatArgs,
                    )
                    val localizedMessage = stringTranslator.get(message.localizationKey, *message.formatArgs)
                    BulkImportError(
                        englishMessage = englishMessage,
                        localizedMessage = localizedMessage,
                        key = message.localizationKey,
                        code = BulkImportIssueCodeInfo.codeForServiceErrorCode(throwable.errorCode)
                            ?: BulkImportIssueCodeInfo.codeForServiceExceptionKey(message.localizationKey),
                    )
                }
            }
            else -> null
        }
    }
}

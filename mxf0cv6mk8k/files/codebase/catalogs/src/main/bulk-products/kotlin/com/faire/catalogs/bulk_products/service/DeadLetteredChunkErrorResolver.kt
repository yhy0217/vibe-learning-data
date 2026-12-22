package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException
import com.faire.api.RuntimeTimeoutException
import com.faire.api.SiteIsOverloadedException
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.google.common.base.Throwables
import java.io.IOException

private const val GENERIC_ERROR_KEY = "xlsx_bulk_uploader.error.generic_product_error"
private const val TIMEOUT_ERROR_KEY = "xlsx_bulk_uploader.error.timeout_product_error"
private const val TIMEOUT_MESSAGE = "Timeout"
private const val CANCELED_CALL_MESSAGE = "Canceled"

internal object DeadLetteredChunkErrorResolver {
    fun buildChunkError(
        stringTranslator: StringTranslator,
        localeKey: LocaleKey,
        localizationKey: String,
    ): BulkImportError {
        val englishMessage = stringTranslator.get(LocaleKey.ENGLISH, localizationKey)
        return BulkImportError(
            englishMessage = englishMessage,
            localizedMessage = if (localeKey == LocaleKey.ENGLISH) {
                englishMessage
            } else {
                stringTranslator.get(localeKey, localizationKey)
            },
            key = localizationKey,
            code = BulkImportIssueCodeInfo.codeForKey(localizationKey),
        )
    }

    fun resolveErrorLocalizationKey(cause: Throwable?): String {
        return if (isCausedByServerTimeout(cause)) TIMEOUT_ERROR_KEY else GENERIC_ERROR_KEY
    }

    private fun isCausedByServerTimeout(cause: Throwable?): Boolean {
        if (cause == null) {
            return false
        }

        return Throwables.getCausalChain(cause).any { isServerTimeout(it) }
    }

    // Matching on exception shapes is a heuristic: a product update that blows the server deadline never reaches the
    // bulk uploader as a dedicated deadline-exceeded status, and which shape it arrives in depends on where the
    // deadline fired. RuntimeTimeoutException means the ambient deadline was already spent before the outgoing call
    // started; a 529 (or a "Timeout" message) means the server mapped its own blown deadline into the response; and a
    // canceled IOException means the ambient deadline fired mid-flight and OkHttp canceled the call before any
    // response was parsed.
    private fun isServerTimeout(throwable: Throwable): Boolean {
        return when (throwable) {
            is RuntimeTimeoutException -> true
            is ApiException -> throwable.reportsTimeout()
            is IOException -> throwable.hasMessage(CANCELED_CALL_MESSAGE)
            else -> false
        }
    }

    private fun ApiException.reportsTimeout(): Boolean {
        return statusCode == SiteIsOverloadedException.STATUS_CODE || hasMessage(TIMEOUT_MESSAGE)
    }

    private fun Throwable.hasMessage(expected: String): Boolean {
        return message?.trim().equals(expected, ignoreCase = true)
    }
}

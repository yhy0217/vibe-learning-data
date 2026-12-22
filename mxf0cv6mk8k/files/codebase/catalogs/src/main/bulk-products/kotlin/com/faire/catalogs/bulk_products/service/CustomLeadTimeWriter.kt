package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride
import com.faire.catalogs.products.api.ProductLeadTimeUpdater
import com.faire.common.toToken
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product
import com.faire.service.ServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CUSTOM_LEAD_TIME_NOT_SAVED = "xlsx_bulk_uploader.error.custom_lead_time_not_saved"
private const val CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON =
    "xlsx_bulk_uploader.error.custom_lead_time_not_saved_unknown_reason"

@Singleton
internal class CustomLeadTimeWriter @Inject constructor(
    private val productLeadTimeUpdater: ProductLeadTimeUpdater,
    private val stringTranslator: StringTranslator,
) {
    fun write(
        product: Product,
        parseResult: ProductOrOptionDataParser.ParseResult,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
    ): Set<Int> {
        if (!parseResult.hasCustomLeadTimeChanged()) return setOf()

        val rejection = try {
            productLeadTimeUpdater.updateProductLeadTime(
                productToken = product.token!!.toToken(),
                leadTimeConfig = parseResult.customLeadTimeRange?.toLeadTimeConfig(),
            )
            return (parseResult.productOptionMapping.values + parseResult.prepackMapping.values).toSet()
        } catch (apiException: ApiException) {
            apiException
        } catch (serviceException: ServiceException) {
            serviceException
        }
        importLogger.logRowErrors(productOrOptionDataRows, notSavedError(rejection))
        return setOf()
    }

    private fun notSavedError(rejection: Exception): BulkImportError {
        val reason = ImportThrowableErrorResolver.resolve(rejection, stringTranslator)
            ?.takeIf { resolved -> SharedErrorKeyOverride.entries.any { it.bulkKey == resolved.key } }
            ?: return BulkImportError(
                englishMessage = stringTranslator.get(ENGLISH, CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON),
                localizedMessage = stringTranslator.get(CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON),
                key = CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON,
                code = BulkImportIssueCodeInfo.codeForKey(CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON),
            )
        return BulkImportError(
            englishMessage = stringTranslator.get(
                ENGLISH,
                CUSTOM_LEAD_TIME_NOT_SAVED,
                mapOf("reason" to reason.englishMessage),
            ),
            localizedMessage = stringTranslator.get(CUSTOM_LEAD_TIME_NOT_SAVED, mapOf("reason" to reason.localizedMessage)),
            key = CUSTOM_LEAD_TIME_NOT_SAVED,
            code = BulkImportIssueCodeInfo.codeForKey(CUSTOM_LEAD_TIME_NOT_SAVED),
        )
    }
}

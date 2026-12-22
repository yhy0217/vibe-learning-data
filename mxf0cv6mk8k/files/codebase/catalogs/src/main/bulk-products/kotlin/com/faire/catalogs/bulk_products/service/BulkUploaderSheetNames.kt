package com.faire.catalogs.bulk_products.service

import com.faire.common.mapToSet
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXCEL_SHEET_NAME_MAX_LENGTH = 31
private const val PRODUCTS_KEY = "xlsx_bulk_uploader.sheets.products"
private const val INSTRUCTIONS_KEY = "xlsx_bulk_uploader.sheets.instructions"
private const val TIPS_KEY = "xlsx_bulk_uploader.instructions.title_v2"
private const val DEFINITIONS_KEY = "xlsx_bulk_uploader.sheets.definitions"
private const val DATA_OPTIONS_KEY = "xlsx_bulk_uploader.sheets.data_options"
private const val EXAMPLES_KEY = "xlsx_bulk_uploader.vbs_v2.example.sheet_name"
private const val IMPORT_ISSUES_KEY = "xlsx_bulk_uploader.import_result.sheet_name"
private val AUXILIARY_SHEET_NAME_KEYS =
    listOf(INSTRUCTIONS_KEY, TIPS_KEY, DEFINITIONS_KEY, DATA_OPTIONS_KEY, EXAMPLES_KEY, IMPORT_ISSUES_KEY)

/** The tab names of the bulk-upload template, translated and cut to Excel's sheet-name limit. */
@Singleton
class BulkUploaderSheetNames @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) {
    fun instructions(): String = truncate(stringTranslator.get(INSTRUCTIONS_KEY))

    fun products(): String = truncate(stringTranslator.get(PRODUCTS_KEY))

    fun tips(): String = truncate(stringTranslator.get(TIPS_KEY))

    fun definitions(): String = truncate(stringTranslator.get(DEFINITIONS_KEY))

    fun dataOptions(): String = truncate(stringTranslator.get(DATA_OPTIONS_KEY))

    fun examples(): String = truncate(stringTranslator.get(EXAMPLES_KEY))

    fun importIssues(localeKey: LocaleKey): String = truncate(stringTranslator.get(localeKey, IMPORT_ISSUES_KEY))

    /** The products tab name before any language suffix is appended; callers truncate the final name. */
    fun productsBaseName(localeKey: LocaleKey): String = stringTranslator.get(localeKey, PRODUCTS_KEY)

    /** Every template tab except the products tab, as named in the given locale. */
    fun auxiliaryTabNames(localeKey: LocaleKey): Set<String> =
        AUXILIARY_SHEET_NAME_KEYS.mapToSet { truncate(stringTranslator.get(localeKey, it)) }

    companion object {
        fun truncate(sheetName: String): String = sheetName.take(EXCEL_SHEET_NAME_MAX_LENGTH)
    }
}

package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_GROUP_COUNT
import com.faire.core.csv.CoreCsvStringsBundleProvider
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.xlsx.rows.UnvalidatedRow
import com.ibm.icu.text.MessageFormat
import java.util.Locale
import java.util.MissingResourceException
import java.util.ResourceBundle

private const val KEY_PREFIX = "xlsx_bulk_uploader."
private const val CASE_SIZE_INSTRUCTION_KEY = "${KEY_PREFIX}mandatory_case_size"
private const val FALSE_LABEL_KEY = "${KEY_PREFIX}editable_boolean_column.false_value"
private const val MIN_INSTRUCTION_CELLS = 2
private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Keeps the standard template's second row out of product data when sorting moves it below the hidden
 * identifier row. Recognition uses the texts the template writes into that row, including Case Size,
 * across export locales because the upload can use a different locale.
 * The newer layout's requirement, description, and example rows are not recognized.
 */
object TemplateInstructionRowRecognizer {
    private val normalizedInstructions: Set<String> by lazy {
        val locales = LocaleKey.ALL_LOCALES + LocaleKey.ENGLISH_GB + LocaleKey.ENGLISH_AU
        locales.asSequence().flatMap { loadInstructions(it.toJavaLocale()).values.asSequence().flatten() }.toSet()
    }

    fun isInstructionRow(row: UnvalidatedRow, reservedColumnIndices: Set<Int>): Boolean {
        var instructionCells = 0
        for (cell in row.cells) {
            if (cell.columnIndex in reservedColumnIndices || cell.value.isBlank()) continue
            if (!isInstructionText(cell.value)) return false

            instructionCells++
        }
        return instructionCells >= MIN_INSTRUCTION_CELLS
    }

    internal fun isInstructionText(value: String): Boolean = value.trim().lowercase() in normalizedInstructions

    internal fun loadInstructions(
        locale: Locale,
        loadBundle: (String, Locale) -> ResourceBundle? = ::readBundle,
    ): Map<String, List<String>> {
        val bulkProductsPath = CatalogsBrandBulkProductsStringsBundleProvider().bundleResourcePath()
        val english = loadBundle(bulkProductsPath, Locale.ENGLISH)
        val localized = loadBundle(bulkProductsPath, locale)
        val csvPath = CoreCsvStringsBundleProvider().bundleResourcePath()
        val csvEnglish = loadBundle(csvPath, Locale.ENGLISH)
        val csvLocalized = loadBundle(csvPath, locale)
        val keys = english?.keySet().orEmpty() + localized?.keySet().orEmpty()
        return buildMap {
            for (key in keys) {
                // Keep the existing Case Size key so already-exported templates and translations still match.
                val isSubheader = key.startsWith(KEY_PREFIX) && key.endsWith("_subheader")
                if (!isSubheader && key != CASE_SIZE_INSTRUCTION_KEY) continue

                runCatching {
                    renderInstructions(key, locale) { patternKey ->
                        if (patternKey == FALSE_LABEL_KEY) {
                            getPattern(patternKey, csvLocalized, csvEnglish)
                        } else {
                            getPattern(patternKey, localized, english)
                        }
                    }
                }.onSuccess { put(key, it) }
                    .onFailure { warnSkippedEntry(it, locale, key) }
            }
        }
    }

    private fun renderInstructions(key: String, locale: Locale, getPattern: (String) -> String): List<String> {
        fun label(fullKey: String): String {
            val message = MessageFormat(getPattern(fullKey), locale)
            check(message.argumentNames.isEmpty()) { "Unexpected arguments in $fullKey" }
            return message.format(emptyArray<Any>())
        }

        fun textType(): String = label("${KEY_PREFIX}customization_type.text_input")

        val message = MessageFormat(getPattern(key), locale)
        val samples = when (key.removePrefix(KEY_PREFIX)) {
            CASE_SIZE_INSTRUCTION_KEY.removePrefix(KEY_PREFIX) -> listOf(
                mapOf(
                    "0" to label("${KEY_PREFIX}by_the_item_selling_method").trim(),
                    "1" to label("${KEY_PREFIX}open_sizing_selling_method").trim(),
                ),
            )
            // CustomizationGroupColumnDefinitionBuilder defines these arguments for the exported template.
            "mandatory_customization_name_subheader" -> listOf(mapOf("groupNumber" to "1"))
            "mandatory_if_group_filled_subheader" ->
                (2..CUSTOMIZATION_GROUP_COUNT).map { mapOf("groupNumber" to it.toString()) }
            "mandatory_dropdown_customization_subheader" ->
                listOf(mapOf("dropdownType" to label("${KEY_PREFIX}customization_type.list_of_options")))
            "mandatory_text_customization_subheader" ->
                listOf(mapOf("textType" to textType(), "defaultCharLimit" to CUSTOMIZATION_CHAR_LIMIT_MAX.toString()))
            "optional_customization_type_subheader" -> listOf(mapOf("textType" to textType()))
            "optional_moq_type_subheader" ->
                listOf(label(FALSE_LABEL_KEY), label("${KEY_PREFIX}case_pack_moq_type")).map { mapOf("0" to it) }
            "optional_published_default_subheader" ->
                listOf(mapOf("0" to label("${KEY_PREFIX}product_or_option_status.published")))
            "optional_unspecified_default_subheader" -> {
                val defaults = listOf(label(FALSE_LABEL_KEY), label("${KEY_PREFIX}min_order_quantity_header")) + zeroCharges()
                defaults.map { mapOf("0" to it) }
            }

            else -> listOf(mapOf())
        }
        return samples.map { args ->
            check(args.keys.containsAll(message.argumentNames)) { "Missing sample arguments for $key" }
            message.format(args).trim().lowercase()
        }.filter { it.isNotEmpty() }
    }

    private fun getPattern(key: String, localized: ResourceBundle?, english: ResourceBundle?): String {
        return when {
            localized != null && localized.containsKey(key) -> localized.getString(key)
            else -> checkNotNull(english).getString(key)
        }
    }

    private fun readBundle(path: String, locale: Locale): ResourceBundle? {
        val control = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
        return runCatching {
            ResourceBundle.getBundle(path, locale, control)
        }.onFailure {
            if (it !is MissingResourceException || it.cause != null) warnSkippedEntry(it, locale, path)
        }.getOrNull()
    }

    private fun warnSkippedEntry(failure: Throwable, locale: Locale, key: String) {
        logger.warn(
            failure,
            "Unable to load bulk upload template instruction",
            CustomLogDetails.metadata("locale" to locale.toLanguageTag(), "key" to key),
        )
    }

    private fun zeroCharges(): List<String> {
        // BulkUploaderLocalizedStrings.getCurrencySymbol supplies the prefix independently of the user's currency locale.
        return listOf("", "$", "£", "€", "MX$").flatMap { symbol -> listOf("${symbol}0.00", "${symbol}0,00") }
    }
}

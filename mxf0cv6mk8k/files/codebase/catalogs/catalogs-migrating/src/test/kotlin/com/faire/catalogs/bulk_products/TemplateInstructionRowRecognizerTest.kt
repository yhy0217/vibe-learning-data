package com.faire.catalogs.bulk_products

import com.faire.core.csv.CoreCsvStringsBundleProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.ibm.icu.text.MessageFormat
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.StringReader
import java.util.Locale
import java.util.PropertyResourceBundle
import java.util.ResourceBundle

private const val MANDATORY_KEY = "xlsx_bulk_uploader.mandatory_subheader"
private const val OPTIONAL_KEY = "xlsx_bulk_uploader.optional_subheader"
private const val MOQ_KEY = "xlsx_bulk_uploader.optional_moq_type_subheader"
private const val CASE_SIZE_KEY = "xlsx_bulk_uploader.mandatory_case_size"
private const val BY_THE_ITEM_KEY = "xlsx_bulk_uploader.by_the_item_selling_method"
private const val OPEN_SIZING_KEY = "xlsx_bulk_uploader.open_sizing_selling_method"
private const val PRODUCT_NAME = "Ceramic mug"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class TemplateInstructionRowRecognizerTest {
    @ParameterizedTest
    @ValueSource(strings = ["fr", "it", "nl", "de", "es", "pt", "sv", "da", "pl"])
    fun `recognizes translated instructions including formatted defaults`(languageTag: String) {
        val bundle = ResourceBundle.getBundle(
            CatalogsBrandBulkProductsStringsBundleProvider().bundleResourcePath(),
            Locale.forLanguageTag(languageTag),
        )
        val mandatory = bundle.getString(MANDATORY_KEY)
        val optional = bundle.getString(OPTIONAL_KEY)
        val published = bundle.getString("xlsx_bulk_uploader.product_or_option_status.published")
        val defaultStatus = bundle.getString("xlsx_bulk_uploader.optional_published_default_subheader")
            .replace("{0}", published)
        val defaultCharge = bundle.getString("xlsx_bulk_uploader.optional_unspecified_default_subheader")
            .replace("{0}", "€0,00")
        val row = row("  ${mandatory.uppercase()}  ", optional, defaultStatus, defaultCharge, "  ", "Previous import issue")

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf(5))).isTrue()
    }

    @Test
    fun `recognizes rendered customization instructions`() {
        val row = row(
            "Mandatory for Custom Field 1. A customisable product needs at least one custom field",
            "Mandatory if anything else in Custom Field 5 is filled",
            "Mandatory for List of options custom fields. Use a comma separated list and leave blank for other types",
            "Mandatory for Text input custom fields, defaults to 1000 when blank. Leave blank for other types",
        )

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf())).isTrue()
    }

    @Test
    fun `does not treat arbitrary text as an instruction default`() {
        val row = row("Mandatory", "Optional, defaults to a real product description")

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf())).isFalse()
    }

    @ParameterizedTest
    @MethodSource("instructionLocales")
    fun `recognizes the rendered Case Size instruction`(localeKey: LocaleKey) {
        val locale = localeKey.toJavaLocale()
        val row = row(renderCaseSizeInstruction(locale), renderInstruction(locale, MANDATORY_KEY))

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf())).isTrue()
    }

    @Test
    fun `keeps a product row that contains Case Size instruction text`() {
        val row = row(renderCaseSizeInstruction(Locale.ENGLISH), "Mandatory", PRODUCT_NAME)

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf())).isFalse()
    }

    @Test
    fun `blank or reserved cells alone are not instructions`() {
        val row = row("  ", "Mandatory")

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf(1))).isFalse()
    }

    @Test
    fun `one populated cell outside reserved columns is not an instruction row`() {
        val row = row("Mandatory", "  ", "Optional")

        assertThat(TemplateInstructionRowRecognizer.isInstructionRow(row, reservedColumnIndices = setOf(2))).isFalse()
    }

    @Test
    fun `malformed localized pattern is skipped without losing other instructions`() {
        val bulkProductsPath = CatalogsBrandBulkProductsStringsBundleProvider().bundleResourcePath()
        val french = PropertyResourceBundle(StringReader("$MANDATORY_KEY=Obligatoire {\n$OPTIONAL_KEY=Facultatif"))
        val instructions = TemplateInstructionRowRecognizer.loadInstructions(Locale.FRENCH) { path, locale ->
            if (path == bulkProductsPath && locale == Locale.FRENCH) french else ResourceBundle.getBundle(path, locale)
        }

        assertThat(instructions)
            .doesNotContainKey(MANDATORY_KEY)
            .containsEntry(OPTIONAL_KEY, listOf("facultatif"))
    }

    @Test
    fun `uses the English false label when the localized bundle lacks it`() {
        val csvPath = CoreCsvStringsBundleProvider().bundleResourcePath()
        val frenchCsv = PropertyResourceBundle(StringReader(""))
        val instructions = TemplateInstructionRowRecognizer.loadInstructions(Locale.FRENCH) { path, locale ->
            if (path == csvPath && locale == Locale.FRENCH) frenchCsv else ResourceBundle.getBundle(path, locale)
        }

        assertThat(instructions.getValue(MOQ_KEY)).contains("facultatif, la valeur par défaut est no")
    }

    @Test
    fun `every English subheader and the Case Size instruction have rendered patterns`() {
        val english = ResourceBundle.getBundle(
            CatalogsBrandBulkProductsStringsBundleProvider().bundleResourcePath(),
            Locale.ENGLISH,
        )
        val subheaderKeys = english.keySet().filter { it.startsWith("xlsx_bulk_uploader.") && it.endsWith("_subheader") }
        val instructions = TemplateInstructionRowRecognizer.loadInstructions(Locale.ENGLISH)

        assertThat(instructions[CASE_SIZE_KEY]).describedAs(CASE_SIZE_KEY).isNotEmpty()
        assertThat(subheaderKeys).isNotEmpty().allSatisfy { key ->
            assertThat(instructions[key]).describedAs(key).isNotEmpty()
        }
    }

    private fun renderCaseSizeInstruction(locale: Locale): String {
        return renderInstruction(
            locale,
            CASE_SIZE_KEY,
            renderInstruction(locale, BY_THE_ITEM_KEY).trim(),
            renderInstruction(locale, OPEN_SIZING_KEY).trim(),
        )
    }

    private fun renderInstruction(locale: Locale, key: String, vararg args: String): String {
        val bundle = ResourceBundle.getBundle(
            CatalogsBrandBulkProductsStringsBundleProvider().bundleResourcePath(),
            locale,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES),
        )
        return MessageFormat(bundle.getString(key), locale).format(args)
    }

    private fun row(vararg values: String): UnvalidatedRow {
        return UnvalidatedRow(
            rowNumber = 4,
            cells = values.mapIndexed { index, value ->
                UnvalidatedCell(columnIndex = index, type = CellType.String, value = value)
            },
        )
    }

    companion object {
        @JvmStatic
        fun instructionLocales(): Set<LocaleKey> = LocaleKey.ALL_LOCALES + LocaleKey.ENGLISH_GB + LocaleKey.ENGLISH_AU
    }
}

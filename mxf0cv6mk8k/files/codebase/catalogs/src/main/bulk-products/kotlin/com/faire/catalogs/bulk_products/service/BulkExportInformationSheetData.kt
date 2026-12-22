package com.faire.catalogs.bulk_products.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_GROUP_COUNT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_OPTIONS_DELIMITER
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusTranslationProvider
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.settings.Settings
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import com.faire.xlsx.writers.StreamingXlsxWriterAndFormatter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

private const val EXAMPLE_SHEETS_LINK = "https://docs.google.com/spreadsheets/d/19c3EsQIaB_SRnC2yjjlnUVyQlKwpyzjQ/"
private const val SUBMIT_REQUEST_LINK =
    "https://www.faire.com/support?contact=true"
private const val FIRST_CUSTOMIZATION_GROUP_NUMBER = 1
private const val IMAGE_FILE_EXTENSION = ".jpg"
private const val INSTRUCTIONS_COLUMN_WIDTH = StreamingXlsxWriterAndFormatter.MAX_COLUMN_WIDTH_CHARACTERS

@Singleton
internal class BulkExportInformationSheetData @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
) {
    fun getInstructionsSheet(brandToken: Token<BRAND>): WritableSheet {
        val instructionsColumnDefinition = ReadOnlyStringColumn<ProductOrOptionData>(
            columnIndex = 0,
            displayName = stringTranslator.get("xlsx_bulk_uploader.instructions.title"),
            identifier = ProductColumnIdentifier.INSTRUCTIONS,
            writeFunction = { null },
            width = INSTRUCTIONS_COLUMN_WIDTH,
            overrideHeaderColor = ColumnHeaderColor(primary = XlsxColorEnum.LIGHT_GREEN.color),
        )

        val builder = WritableSheet.Builder()

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        builder.addCellAsRow(instructionsColumnDefinition.writeHeader())
        addBlankRow(builder)
        addTextRow(builder, getGeneralInstructions())
        addBlankRow(builder)
        addTextRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.resources_part_1"))
        addLinkRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.examples_link_text"), EXAMPLE_SHEETS_LINK)
        addTextRow(
            builder,
            stringTranslator.get(
                "xlsx_bulk_uploader.instructions.resources_part_2",
                bulkUploaderLocalizedStrings.getDefinitions(),
                bulkUploaderLocalizedStrings.getDataOptions(),
            ),
        )
        addBlankRow(builder)
        addTextRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.general_tips"))
        addBlankRow(builder)
        addTextRow(
            builder,
            stringTranslator.get("xlsx_bulk_uploader.instructions.option_tips", bulkUploaderLocalizedStrings.getDefinitions()),
        )
        addBlankRow(builder)
        addTextRow(
            builder,
            stringTranslator.get("xlsx_bulk_uploader.instructions.prepack_tips", bulkUploaderLocalizedStrings.getPrepack()),
        )
        addBlankRow(builder)
        addTextRow(
            builder,
            stringTranslator.get(
                "xlsx_bulk_uploader.instructions.multiple_options_tips",
                bulkUploaderLocalizedStrings.getMultipleSize(),
            ),
        )
        addBlankRow(builder)
        addCustomProductTips(builder, urlFactory)
        if (usesLlmBulkUploadImageCopy(brandToken)) {
            addImageInstructions(builder)
        } else {
            addLegacyImageInstructions(builder)
        }
        addLinkRow(
            builder,
            stringTranslator.get("xlsx_bulk_uploader.instructions.image_guidelines_link_text"),
            urlFactory.supportArticle(SupportArticle.PRODUCT_IMAGE_GUIDELINES).toString(),
        )
        addBlankRow(builder)
        addTextRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.questions"))
        addLinkRow(
            builder,
            stringTranslator.get("xlsx_bulk_uploader.instructions.help_center_link_text"),
            urlFactory.supportArticle(SupportArticle.BULK_UPLOADER).toString(),
        )
        addLinkRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.submit_request"), SUBMIT_REQUEST_LINK)

        return builder.buildSheet(
            name = bulkUploaderLocalizedStrings.getInstructions(),
            configuration = SheetConfiguration(
                numHeaderRows = 1,
                columnDefinitions = listOf(instructionsColumnDefinition),
                makeAllStringCellsReadOnly = true,
                headerFontSize = 18F,
                boldHeaderRowIndices = listOf(SheetsGenerator.DISPLAY_NAME_ROW_INDEX),
                allowColumnHeaderColorOverrides = true,
            ),
        )
    }

    private fun addCustomProductTips(builder: WritableSheet.Builder, urlFactory: UrlFactory) {
        val firstGroupNumber = mapOf("groupNumber" to FIRST_CUSTOMIZATION_GROUP_NUMBER.toString())
        addTextRow(
            builder,
            stringTranslator.get(
                "xlsx_bulk_uploader.instructions.custom_product_tips_v3",
                mapOf(
                    "customizableHeader" to stringTranslator.get("xlsx_bulk_uploader.customizable_header"),
                    "yes" to bulkUploaderLocalizedStrings.getTrue(),
                    "groupCount" to CUSTOMIZATION_GROUP_COUNT.toString(),
                    "nameHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_name_header", firstGroupNumber),
                    "typeHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_type_header", firstGroupNumber),
                    "optionsHeader" to
                        stringTranslator.get("xlsx_bulk_uploader.customization_options_header", firstGroupNumber),
                    "charLimitHeader" to
                        stringTranslator.get("xlsx_bulk_uploader.customization_char_limit_header", firstGroupNumber),
                    "textType" to stringTranslator.get(CustomizationFieldType.TEXT.labelKey),
                    "dropdownType" to stringTranslator.get(CustomizationFieldType.DROPDOWN.labelKey),
                    "fileType" to stringTranslator.get(CustomizationFieldType.FILE.labelKey),
                    "optionsDelimiter" to CUSTOMIZATION_OPTIONS_DELIMITER,
                    "leadTimeHeader" to stringTranslator.get("xlsx_bulk_uploader.custom_lead_time_header"),
                ),
            ),
        )
        addLinkRow(
            builder,
            stringTranslator.get("xlsx_bulk_uploader.instructions.custom_product_tips_link_text_v3"),
            urlFactory.supportArticle(SupportArticle.CUSTOMIZABLE_PRODUCTS).toString(),
        )
        addBlankRow(builder)
    }

    private fun usesLlmBulkUploadImageCopy(brandToken: Token<BRAND>): Boolean {
        return settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) &&
            settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
    }

    private fun addImageInstructions(builder: WritableSheet.Builder) {
        val localizedStatuses = productOrOptionStatusTranslationProvider.get()
        addTextRow(
            builder,
            stringTranslator.get(
                "xlsx_bulk_uploader.instructions.images_v2",
                mapOf(
                    "extension" to IMAGE_FILE_EXTENSION,
                    "maxSizeMb" to ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true).maxSizeInMegabytes,
                    "publishedStatus" to localizedStatuses.publishedStatusString,
                    "draftStatus" to localizedStatuses.draftStatusString,
                    "productImagesColumn" to stringTranslator.get("xlsx_bulk_uploader.product_images_header"),
                ),
            ),
        )
        addBlankRow(builder)
        addTextRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.image_tips_v3"))
    }

    private fun addLegacyImageInstructions(builder: WritableSheet.Builder) {
        val localizedStatuses = productOrOptionStatusTranslationProvider.get()
        addTextRow(
            builder,
            stringTranslator.get(
                "xlsx_bulk_uploader.instructions.images",
                IMAGE_FILE_EXTENSION,
                stringTranslator.get("xlsx_bulk_uploader.portal_tab_name.bulk_upload"),
                localizedStatuses.activeStatusString,
                localizedStatuses.draftStatusString,
            ),
        )
        addBlankRow(builder)
        addTextRow(builder, stringTranslator.get("xlsx_bulk_uploader.instructions.image_tips_v2"))
    }

    private fun addBlankRow(builder: WritableSheet.Builder) {
        builder.addTextRows("")
    }

    private fun addTextRow(builder: WritableSheet.Builder, text: String) {
        builder.addCellAsRow(builder.createPlainTextCell(columnIndex = 0, text = text), fitHeight(text))
    }

    private fun addLinkRow(builder: WritableSheet.Builder, text: String, link: String) {
        builder.addCellAsRow(builder.createHyperlinkCell(text = text, link = link), fitHeight(text))
    }

    private fun fitHeight(text: String): Float =
        InstructionsRowHeightCalculator.heightInPoints(text, columnWidthCharacters = INSTRUCTIONS_COLUMN_WIDTH)

    private fun getGeneralInstructions(): String {
        val basicGeneralInstructions = stringTranslator.get(
            "xlsx_bulk_uploader.instructions.general",
            bulkUploaderLocalizedStrings.getProducts(),
            stringTranslator.get("xlsx_bulk_uploader.instructions.google_sheet_download"),
            stringTranslator.get("xlsx_bulk_uploader.sheets.products") + " -> " +
                stringTranslator.get("xlsx_bulk_uploader.portal_tab_name.bulk_upload"),
            bulkUploaderLocalizedStrings.getDefinitions(),
        )

        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull() ?: return basicGeneralInstructions

        val primaryLocale = localeKeyProvider.get()
        val catalogLanguages = (brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(brandToken) - primaryLocale)
            .mapToSet { it.language }
        if (catalogLanguages.isEmpty()) return basicGeneralInstructions

        val catalogLanguageNames = catalogLanguages.asSequence()
            .sorted()
            .map { stringTranslator.getLanguageName(it) }
            .toList()

        return stringTranslator.get(
            "xlsx_bulk_uploader.instructions.general_with_translations",
            bulkUploaderLocalizedStrings.getProducts(),
            stringTranslator.get("xlsx_bulk_uploader.instructions.google_sheet_download"),
            stringTranslator.get("xlsx_bulk_uploader.sheets.products") + " -> " +
                stringTranslator.get("xlsx_bulk_uploader.portal_tab_name.bulk_upload"),
            bulkUploaderLocalizedStrings.getDefinitions(),
            stringTranslator.concatenateListWithAnd(catalogLanguageNames),
        )
    }
}

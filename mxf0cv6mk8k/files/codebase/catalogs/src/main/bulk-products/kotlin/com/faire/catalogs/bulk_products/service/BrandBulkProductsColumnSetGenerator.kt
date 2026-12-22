package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEST_SELLER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_REQUIRED
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FAIRE_MANAGED_ON_HAND
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HAS_CUSTOMIZATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PER_STYLE_MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PREORDERABLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_DUTCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ITALIAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_PORTUGUESE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_SPANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_SWEDISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES_FOR_VALIDATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_DUTCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_FRENCH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_GERMAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ITALIAN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_POLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_PORTUGUESE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SPANISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_SWEDISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STYLE_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_CUSTOMIZATION_CHARGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.FilterableColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.export_column_templates.service.ExportColumnTemplate
import com.faire.catalogs.bulk_products.export_column_templates.service.WeightsAndDimsExportTemplate
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.money.CurrencyUnitConstants.MXN
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionDatabaseConstraints.BRAND_CODE_MAX_LENGTH
import com.faire.product.ProductVariationMapDatabaseConstraints.ENTRY_NAME_MAX_LENGTH
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.Product
import com.faire.settings.BrandPricingSetting.RETAIL_PRICING_PARITY_ENFORCEMENT_220822
import com.faire.settings.CoreInternationalSettings
import com.faire.settings.ProductEditorSetting
import com.faire.settings.Settings
import com.faire.taxes.utils.VatUtils
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.colors.XlsxColorEnum.DARK_BLUE
import com.faire.xlsx.colors.XlsxColorEnum.DARK_CYAN
import com.faire.xlsx.colors.XlsxColorEnum.DARK_GREEN
import com.faire.xlsx.colors.XlsxColorEnum.DARK_PINK
import com.faire.xlsx.colors.XlsxColorEnum.DARK_YELLOW
import com.faire.xlsx.colors.XlsxColorEnum.LIGHT_BLUE
import com.faire.xlsx.colors.XlsxColorEnum.LIGHT_CYAN
import com.faire.xlsx.colors.XlsxColorEnum.LIGHT_GREEN
import com.faire.xlsx.colors.XlsxColorEnum.LIGHT_PINK
import com.faire.xlsx.colors.XlsxColorEnum.LIGHT_YELLOW
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.BulkImportTemplateType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.ColumnSetGenerator
import com.faire.xlsx.columns.EditableBooleanColumn
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.EditableDateColumn
import com.faire.xlsx.columns.EditableDelimiterSeparatedStringValueColumn
import com.faire.xlsx.columns.EditableIntegerColumn
import com.faire.xlsx.columns.EditablePriceColumn
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import misk.scope.ActionScoped
import org.jetbrains.annotations.PropertyKey
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.AUD
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import java.text.DecimalFormat
import java.util.Optional
import kotlin.jvm.optionals.getOrNull
import kotlin.math.abs

private const val TAX_RATE_EPSILON = 0.0001

// TODO: Replace completely with PostActivationLinesheetStyleProperties
private val columColorDefinitionsV1 = mapOf(
    "PRODUCT_INFO_GROUP_COLOR" to ColumnHeaderColor(primary = DARK_GREEN.color, secondary = LIGHT_GREEN.color),
    "PRODUCT_IMAGE_GROUP_COLOR" to ColumnHeaderColor(primary = DARK_YELLOW.color, secondary = LIGHT_YELLOW.color),
    "PRODUCT_OPTION_GROUP_COLOR" to ColumnHeaderColor(primary = DARK_CYAN.color, secondary = LIGHT_CYAN.color),
    "ATTRIBUTE_GROUP_COLOR" to ColumnHeaderColor(primary = DARK_PINK.color, secondary = LIGHT_PINK.color),
    "SHIPMENT_GROUP_COLOR" to ColumnHeaderColor(primary = DARK_BLUE.color, secondary = LIGHT_BLUE.color),
    "INVENTORY_GROUP_COLOR" to ColumnHeaderColor(primary = DARK_CYAN.color, secondary = LIGHT_CYAN.color),
    "CUSTOMIZATION_GROUP_COLOR" to PostActivationLinesheetStyleProperties.CUSTOMIZATION_GROUP_COLOR,
)

// TODO: Replace completely with PostActivationLinesheetStyleProperties
private val OPT_HEADER_TEXT_COLOR = XlsxColorEnum.INDEXED_GREY_40_PERCENT.color

internal abstract class BrandBulkProductsColumnSetGenerator(
    protected val stringTranslator: StringTranslator,
    protected val productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider,
    protected val productOrOptionStatusesConverter: ProductOrOptionStatusConverter,
    protected val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    protected val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    private val actionScopedManuallySetBrandTokenForBulkUpload:
    ActionScoped<Optional<ManuallySetBrandTokenForBulkUpload>>,
    protected val settings: Settings,
    private val productNameMaxLengthResolver: ProductNameMaxLengthResolver,
    private val keyColumnProvider: KeyColumnProvider,
    private val bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    private val columnDefinitionBuilderMap: Map<ProductColumnIdentifier, ColumnDefinitionBuilder<ProductOrOptionData>>,
    private val exportColumnTemplate: ExportColumnTemplate,
    private val weightsAndDimsExportTemplate: WeightsAndDimsExportTemplate,
    private val fulfilledByFaireOutOfStockPreferencesResolver: FulfilledByFaireOutOfStockPreferencesResolver,
) : ColumnSetGenerator<ProductOrOptionData> {
    @Inject
    private lateinit var vatUtils: VatUtils

    protected fun maybeGetColumnDefinitionFromMap(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData>? {
        // First attempt to fetch multibound map of column definition builders
        return when (val columnDefinitionBuilder = columnDefinitionBuilderMap[identifier]) {
            is FilterableColumnDefinitionBuilder -> columnDefinitionBuilder.buildColumnDefinition(
                identifier,
                columnIndex,
                exportColumnFilters,
            )

            is UnfilteredColumnDefinitionBuilder -> columnDefinitionBuilder.buildColumnDefinition(
                identifier,
                columnIndex,
                exportColumnFilters?.brandToken,
            )

            null -> null
            else -> error("Programmer error: unsupported column definition type: ${columnDefinitionBuilder::class}")
        }
    }

    protected fun maybeGetColumnDefinitionSheetValuesFromMap(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues? {
        // First attempt to fetch multibound map of column definition builders
        val columnDefinitionBuilder = columnDefinitionBuilderMap[identifier]
        return columnDefinitionBuilder?.buildColumnDefinitionSheetValues(brandToken, identifier)
    }

    @Suppress("LongMethod")
    open fun getColumnDefinitionForColumnIdentifier(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData>? {
        val productNameMaxLengthBrandToken = resolveBrandToken(exportColumnFilters)
        val mappedColumnDefinition = maybeGetColumnDefinitionFromMap(identifier, columnIndex, exportColumnFilters)
        if (mappedColumnDefinition != null) return mappedColumnDefinition

        // TODO(jamesi): Remove entries as builders are defined
        return when (identifier) {
            // CONVERTED: STATUS_V2

            PRODUCT_TOKEN -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.product_token_header"),
                identifier = PRODUCT_TOKEN,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                writeFunction = { it.token },
                isHidden = false,
                decorator = { this.token = it },
                stringTranslator = stringTranslator,
                maxValueLength = PRODUCT_TOKEN_LENGTH,
            )

            SKU -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.sku_header"),
                identifier = SKU,
                maxValueLength = BRAND_CODE_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.sku = it },
                writeFunction = { it.sku },
                stringTranslator = stringTranslator,
            )

            GTIN -> EditableGtinColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.gtin_header"),
                identifier = GTIN,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                decorator = { this.gtinCode = it },
                writeFunction = { it.gtinCode },
                stringTranslator = stringTranslator,
            )

            FULFILLMENT_BARCODE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.fulfillment_barcode_header"),
                identifier = FULFILLMENT_BARCODE,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                decorator = { this.fulfillmentBarcode = it },
                writeFunction = { it.fulfillmentBarcode },
                stringTranslator = stringTranslator,
            )

            OPTION_STATUS -> {
                val lifecycleStateStrings = productOrOptionStatusTranslationProvider.get()
                EditableConstrainedStringValueColumn(
                    columnIndex = columnIndex,
                    displayName = stringTranslator.get("xlsx_bulk_uploader.option_status_header"),
                    identifier = OPTION_STATUS,
                    overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                    width = 20,
                    overrideMandatoryOptionalTextColor = null,
                    writeFunction = { productOrOptionData ->
                        productOrOptionData.optionStatus?.let { productOrOptionStatusesConverter.toLifecycleStateString(it) }
                    },
                    values = getLocalizedOptionStatusValues(),
                    decorator = { optionStatus = productOrOptionStatusesConverter.fromLifecycleStateString(it) },
                    legacyValuesMapping = mapOf(
                        "Inedito" to lifecycleStateStrings.unpublishedStatusString,
                        "ordinato su prenotazione" to lifecycleStateStrings.backorderedStatusString,
                        "Rupture de stock" to lifecycleStateStrings.outOfStockStatusString,
                    ),
                    stringTranslator = stringTranslator,
                )
            }

            OPTION_IMAGE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.option_image_header"),
                identifier = OPTION_IMAGE,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                writeFunction = { it.optionImage },
                decorator = { optionImage = it },
                stringTranslator = stringTranslator,
            )

            PRODUCT_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.product_name_header"),
                identifier = PRODUCT_NAME,
                width = 60,
                overrideMandatoryOptionalTextColor = null,
                maxValueLength = productNameMaxLengthResolver.maxLength(productNameMaxLengthBrandToken),
                overrideHeaderColor = getColumnColor(
                    "PRODUCT_INFO_GROUP_COLOR",
                ),
                decorator = { this.name = it },
                writeFunction = { it.name },
                stringTranslator = stringTranslator,
            )

            PRODUCT_NAME_ENGLISH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_english",
                identifier = PRODUCT_NAME_ENGLISH,
                localeKey = LocaleKey.ENGLISH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_FRENCH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_french",
                identifier = PRODUCT_NAME_FRENCH,
                localeKey = LocaleKey.FRENCH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_GERMAN -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_german",
                identifier = PRODUCT_NAME_GERMAN,
                localeKey = LocaleKey.GERMAN,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_ITALIAN -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_italian",
                identifier = PRODUCT_NAME_ITALIAN,
                localeKey = LocaleKey.ITALIAN,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_SPANISH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_spanish",
                identifier = PRODUCT_NAME_SPANISH,
                localeKey = LocaleKey.SPANISH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_DUTCH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_dutch",
                identifier = PRODUCT_NAME_DUTCH,
                localeKey = LocaleKey.DUTCH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_PORTUGUESE -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_portuguese",
                identifier = PRODUCT_NAME_PORTUGUESE,
                localeKey = LocaleKey.PORTUGUESE,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_SWEDISH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_swedish",
                identifier = PRODUCT_NAME_SWEDISH,
                localeKey = LocaleKey.SWEDISH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_DANISH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_danish",
                identifier = PRODUCT_NAME_DANISH,
                localeKey = LocaleKey.DANISH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_NAME_POLISH -> getTranslatedProductNameColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.product_name_header_polish",
                identifier = PRODUCT_NAME_POLISH,
                localeKey = LocaleKey.POLISH,
                brandToken = productNameMaxLengthBrandToken,
            )

            PRODUCT_DESCRIPTION -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.description_header"),
                identifier = PRODUCT_DESCRIPTION,
                width = 60,
                overrideMandatoryOptionalTextColor = null,
                maxValueLength = PRODUCT_DESCRIPTION_MAX_LENGTH,
                overrideHeaderColor = getColumnColor(
                    "PRODUCT_INFO_GROUP_COLOR",
                ),
                decorator = { this.description = it },
                writeFunction = { it.description },
                stringTranslator = stringTranslator,
            )

            PRODUCT_DESCRIPTION_ENGLISH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_english",
                identifier = PRODUCT_DESCRIPTION_ENGLISH,
                localeKey = LocaleKey.ENGLISH,
            )

            PRODUCT_DESCRIPTION_FRENCH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_french",
                identifier = PRODUCT_DESCRIPTION_FRENCH,
                localeKey = LocaleKey.FRENCH,
            )

            PRODUCT_DESCRIPTION_GERMAN -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_german",
                identifier = PRODUCT_DESCRIPTION_GERMAN,
                localeKey = LocaleKey.GERMAN,
            )

            PRODUCT_DESCRIPTION_ITALIAN -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_italian",
                identifier = PRODUCT_DESCRIPTION_ITALIAN,
                localeKey = LocaleKey.ITALIAN,
            )

            PRODUCT_DESCRIPTION_SPANISH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_spanish",
                identifier = PRODUCT_DESCRIPTION_SPANISH,
                localeKey = LocaleKey.SPANISH,
            )

            PRODUCT_DESCRIPTION_DUTCH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_dutch",
                identifier = PRODUCT_DESCRIPTION_DUTCH,
                localeKey = LocaleKey.DUTCH,
            )

            PRODUCT_DESCRIPTION_PORTUGUESE -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_portuguese",
                identifier = PRODUCT_DESCRIPTION_PORTUGUESE,
                localeKey = LocaleKey.PORTUGUESE,
            )

            PRODUCT_DESCRIPTION_SWEDISH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_swedish",
                identifier = PRODUCT_DESCRIPTION_SWEDISH,
                localeKey = LocaleKey.SWEDISH,
            )

            PRODUCT_DESCRIPTION_DANISH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_danish",
                identifier = PRODUCT_DESCRIPTION_DANISH,
                localeKey = LocaleKey.DANISH,
            )

            PRODUCT_DESCRIPTION_POLISH -> getTranslatedProductDescriptionColumn(
                columnIndex = columnIndex,
                displayNameStringKey = "xlsx_bulk_uploader.description_header_polish",
                identifier = PRODUCT_DESCRIPTION_POLISH,
                localeKey = LocaleKey.POLISH,
            )

            OPTION_1_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.option_1_name_header",
                ),
                identifier = OPTION_1_NAME,
                width = 25,
                overrideMandatoryOptionalTextColor = null,
                maxValueLength = ENTRY_NAME_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                suggestedValues = getLocalizedOptionNames(),
                decorator = { this.option1Name = it },
                writeFunction = { it.option1Name },
                stringTranslator = stringTranslator,
            )

            OPTION_1_VALUE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.option_1_value_header",
                ),
                identifier = OPTION_1_VALUE,
                maxValueLength = VALUE_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.option1Value = it },
                writeFunction = { it.option1Value },
                stringTranslator = stringTranslator,
            )

            OPTION_2_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.option_2_name_header",
                ),
                identifier = OPTION_2_NAME,
                width = 25,
                overrideMandatoryOptionalTextColor = null,
                maxValueLength = ENTRY_NAME_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                suggestedValues = getLocalizedOptionNames(),
                decorator = { this.option2Name = it },
                writeFunction = { it.option2Name },
                stringTranslator = stringTranslator,
            )

            OPTION_2_VALUE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.option_2_value_header",
                ),
                identifier = OPTION_2_VALUE,
                maxValueLength = VALUE_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.option2Value = it },
                writeFunction = { it.option2Value },
                stringTranslator = stringTranslator,
            )

            OPTION_3_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.option_3_name_header",
                ),
                identifier = OPTION_3_NAME,
                width = 25,
                overrideMandatoryOptionalTextColor = null,
                maxValueLength = ENTRY_NAME_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                suggestedValues = getLocalizedOptionNames(),
                decorator = { this.option3Name = it },
                writeFunction = { it.option3Name },
                stringTranslator = stringTranslator,
            )

            OPTION_3_VALUE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.option_3_value_header",
                ),
                identifier = OPTION_3_VALUE,
                maxValueLength = VALUE_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.option3Value = it },
                writeFunction = { it.option3Value },
                stringTranslator = stringTranslator,
            )

            USD_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.usd_wholesale_price_header"),
                identifier = USD_PRICE_WHOLESALE,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = USD,
                decorator = { this.wholesalePrice = it },
                writeFunction = { it.wholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            USD_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.usd_retail_price_header"),
                identifier = USD_PRICE_RETAIL,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = USD,
                decorator = { this.retailPrice = it },
                writeFunction = { it.retailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            CAD_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.cad_wholesale_price_header"),
                identifier = CAD_PRICE_WHOLESALE,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = CAD,
                decorator = { this.canadianWholesalePrice = it },
                writeFunction = { it.canadianWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            CAD_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.cad_retail_price_header"),
                identifier = CAD_PRICE_RETAIL,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = CAD,
                decorator = { this.canadianRetailPrice = it },
                writeFunction = { it.canadianRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            GBP_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.gbr_wholesale_price_header"),
                identifier = GBP_PRICE_WHOLESALE,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = GBP,
                decorator = { this.ukWholesalePrice = it },
                writeFunction = { it.ukWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            GBP_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.gbr_retail_price_header"),
                identifier = GBP_PRICE_RETAIL,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = GBP,
                decorator = { this.ukRetailPrice = it },
                writeFunction = { it.ukRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            EUR_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.eur_wholesale_price_header"),
                identifier = EUR_PRICE_WHOLESALE,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = EUR,
                decorator = { this.euWholesalePrice = it },
                writeFunction = { it.euWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            EUR_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.eur_retail_price_header"),
                identifier = EUR_PRICE_RETAIL,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = EUR,
                decorator = { this.euRetailPrice = it },
                writeFunction = { it.euRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            AUD_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.aud_wholesale_price_header"),
                identifier = AUD_PRICE_WHOLESALE,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = AUD,
                decorator = { this.australianWholesalePrice = it },
                writeFunction = { it.australianWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            AUD_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.aud_retail_price_header"),
                identifier = AUD_PRICE_RETAIL,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = AUD,
                decorator = { this.australianRetailPrice = it },
                writeFunction = { it.australianRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            MXN_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.mxn_wholesale_price_header"),
                identifier = MXN_PRICE_WHOLESALE,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = MXN,
                decorator = { this.mexicanWholesalePrice = it },
                writeFunction = { it.mexicanWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            MXN_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.mxn_retail_price_header"),
                identifier = MXN_PRICE_RETAIL,
                overrideHeaderColor = getCurrencyColumnColor(),
                width = null,
                overrideMandatoryOptionalTextColor = getCurrencyHeaderTextColor(),
                currencyUnit = MXN,
                decorator = { this.mexicanRetailPrice = it },
                writeFunction = { it.mexicanRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            REDUCED_TAX_RATE -> EditableConstrainedStringValueColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.reduced_vat_header"),
                identifier = REDUCED_TAX_RATE,
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                values = getReducedTaxRatesForBrand().map { it.toSheetKey() },
                decorator = { this.reducedTaxRate = getReducedTaxRatesForBrand().getFromSheetKey(it) },
                writeFunction = { it.reducedTaxRate?.toSheetKey() },
                stringTranslator = stringTranslator,
            )

            USD_TESTER_PRICE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "USD"),
                identifier = USD_TESTER_PRICE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = USD,
                decorator = { this.testerPrice = it },
                writeFunction = { it.testerPrice },
                stringTranslator = stringTranslator,
            )

            CAD_TESTER_PRICE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "CAD"),
                identifier = CAD_TESTER_PRICE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = CAD,
                decorator = { this.canadianTesterPrice = it },
                writeFunction = { it.canadianTesterPrice },
                stringTranslator = stringTranslator,
            )

            GBP_TESTER_PRICE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "GBP"),
                identifier = GBP_TESTER_PRICE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = GBP,
                decorator = { this.ukTesterPrice = it },
                writeFunction = { it.ukTesterPrice },
                stringTranslator = stringTranslator,
            )

            EUR_TESTER_PRICE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "EUR"),
                identifier = EUR_TESTER_PRICE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = EUR,
                decorator = { this.euTesterPrice = it },
                writeFunction = { it.euTesterPrice },
                stringTranslator = stringTranslator,
            )

            AUD_TESTER_PRICE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "AUD"),
                identifier = AUD_TESTER_PRICE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = AUD,
                decorator = { this.australianTesterPrice = it },
                writeFunction = { it.australianTesterPrice },
                stringTranslator = stringTranslator,
            )

            MXN_TESTER_PRICE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price", "MXN"),
                identifier = MXN_TESTER_PRICE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = MXN,
                decorator = { this.mexicanTesterPrice = it },
                writeFunction = { it.mexicanTesterPrice },
                stringTranslator = stringTranslator,
            )

            PER_STYLE_MINIMUM_ORDER_QUANTITY -> {
                throw DeprecatedColumnException(
                    stringTranslator.getError(
                        "xlsx_bulk_uploader.error.deprecated_column_usage",
                        stringTranslator.get("xlsx_bulk_uploader.per_style_moq_header"),
                    ),
                )
            }

            PRODUCT_IMAGES -> EditableDelimiterSeparatedStringValueColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.product_images_header"),
                identifier = PRODUCT_IMAGES,
                overrideHeaderColor = getColumnColor("PRODUCT_IMAGE_GROUP_COLOR"),
                delimiter = PRODUCT_IMAGES_DELIMITER,
                writeFunction = { it.productImages },
                decorator = { this.productImages = it },
            )

            PRODUCT_IMAGES_FOR_VALIDATION -> EditableDelimiterSeparatedStringValueColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.product_images_for_validation_header"),
                identifier = PRODUCT_IMAGES_FOR_VALIDATION,
                overrideHeaderColor = getColumnColor("PRODUCT_IMAGE_GROUP_COLOR"),
                delimiter = PRODUCT_IMAGES_DELIMITER,
                writeFunction = { it.productImages },
                decorator = { this.productImages = it },
            )

            FABRIC_CONTENT -> EditableFabricContentColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.fabric_content_header"),
                overrideHeaderColor = getColumnColor("ATTRIBUTE_GROUP_COLOR"),
                overrideMandatoryOptionalTextColor = null,
                stringTranslator = stringTranslator,
            )

            MADE_IN_COUNTRY -> EditableConstrainedStringValueColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.made_in_country_header"),
                identifier = MADE_IN_COUNTRY,
                overrideHeaderColor = getColumnColor("ATTRIBUTE_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                values = getCountryOptions(),
                writeFunction = { it.madeInCountry?.let { country -> stringTranslator.getCountryName(country) } },
                decorator = { countryName ->
                    this.madeInCountry = if (countryName.isNotBlank()) {
                        stringTranslator.getCountryFromName(countryName)
                    } else {
                        null
                    }
                },
                stringTranslator = stringTranslator,
            )

            PREORDERABLE -> EditablePreorderableColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.preorder_header"),
                overrideHeaderColor = getColumnColor("SHIPMENT_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            SHIP_BY_START_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.ship_by_header",
                ),
                identifier = SHIP_BY_START_DATE,
                overrideHeaderColor = getColumnColor("SHIPMENT_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.shipByStartDate = it?.setTimeForPreorderDates() },
                writeFunction = { it.shipByStartDate },
                stringTranslator = stringTranslator,
            )

            SHIP_BY_END_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.ship_by_end_header",
                ),
                identifier = SHIP_BY_END_DATE,
                overrideHeaderColor = getColumnColor("SHIPMENT_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.shipByEndDate = it?.setTimeForPreorderDates() },
                writeFunction = { it.shipByEndDate },
                stringTranslator = stringTranslator,
            )

            ORDER_BY_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.order_by_header",
                ),
                identifier = ORDER_BY_DATE,
                overrideHeaderColor = getColumnColor("SHIPMENT_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.orderByDate = it?.setTimeForPreorderDates() },
                writeFunction = { it.orderByDate },
                stringTranslator = stringTranslator,
            )

            KEEP_ACTIVE_PAST_ORDER_BY_DATE -> EditableBooleanColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.sell_after_header",
                ),
                identifier = KEEP_ACTIVE_PAST_ORDER_BY_DATE,
                overrideHeaderColor = getColumnColor("SHIPMENT_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.keepActivePastOrderByDate = it },
                writeFunction = { it.keepActivePastOrderByDate },
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            HAS_CUSTOMIZATION -> EditableBooleanColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customizable_header"),
                identifier = HAS_CUSTOMIZATION,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.hasCustomization = it },
                writeFunction = { it.hasCustomization },
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            CUSTOMIZATION_INSTRUCTIONS -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_instructions_header"),
                identifier = CUSTOMIZATION_INSTRUCTIONS,
                maxValueLength = ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS_MAX_LENGTH,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.customizationInstructions = it },
                writeFunction = { it.customizationInstructions },
                stringTranslator = stringTranslator,
            )

            CUSTOMIZATION_INPUT_REQUIRED -> EditableBooleanColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_input_required_header"),
                identifier = CUSTOMIZATION_INPUT_REQUIRED,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                decorator = { this.customizationInputRequired = it },
                writeFunction = { it.customizationInputRequired },
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            CUSTOMIZATION_INPUT_LIMIT -> EditableIntegerColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_input_limit_header",
                ),
                identifier = CUSTOMIZATION_INPUT_LIMIT,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.applyLegacyCustomizationInputLimit(it) },
                writeFunction = { it.customizationInputLimit },
                stringTranslator = stringTranslator,
            )

            CUSTOMIZATION_MOQ -> EditableIntegerColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_moq_header"),
                identifier = CUSTOMIZATION_MOQ,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.customizationMOQ = it },
                writeFunction = { it.customizationMOQ },
                stringTranslator = stringTranslator,
            )

            USD_CUSTOMIZATION_CHARGE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_charge_header"),
                identifier = USD_CUSTOMIZATION_CHARGE,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = USD,
                decorator = { this.customizationCharge = it },
                writeFunction = { it.customizationCharge },
                stringTranslator = stringTranslator,
            )

            CAD_CUSTOMIZATION_CHARGE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_charge_header_currency", "CAD"),
                identifier = CAD_CUSTOMIZATION_CHARGE,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = CAD,
                decorator = { this.canadianCustomizationCharge = it },
                writeFunction = { it.canadianCustomizationCharge },
                stringTranslator = stringTranslator,
            )

            GBP_CUSTOMIZATION_CHARGE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_charge_header_currency", "GBP"),
                identifier = GBP_CUSTOMIZATION_CHARGE,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = GBP,
                decorator = { this.ukCustomizationCharge = it },
                writeFunction = { it.ukCustomizationCharge },
                stringTranslator = stringTranslator,
            )

            EUR_CUSTOMIZATION_CHARGE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_charge_header_currency", "EUR"),
                identifier = EUR_CUSTOMIZATION_CHARGE,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = EUR,
                decorator = { this.euCustomizationCharge = it },
                writeFunction = { it.euCustomizationCharge },
                stringTranslator = stringTranslator,
            )

            AUD_CUSTOMIZATION_CHARGE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_charge_header_currency", "AUD"),
                identifier = AUD_CUSTOMIZATION_CHARGE,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = AUD,
                decorator = { this.australianCustomizationCharge = it },
                writeFunction = { it.australianCustomizationCharge },
                stringTranslator = stringTranslator,
            )

            MXN_CUSTOMIZATION_CHARGE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.customization_charge_header_currency", "MXN"),
                identifier = MXN_CUSTOMIZATION_CHARGE,
                overrideHeaderColor = getColumnColor("CUSTOMIZATION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                currencyUnit = MXN,
                decorator = { this.mexicanCustomizationCharge = it },
                writeFunction = { it.mexicanCustomizationCharge },
                stringTranslator = stringTranslator,
            )

            BEST_SELLER -> EditableBooleanColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.best_seller_header"),
                identifier = BEST_SELLER,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.bestSeller = it },
                writeFunction = { it.bestSeller },
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            TARIFF_CODE -> EditableTariffCodeColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.tariff_code_header"),
                overrideHeaderColor = getColumnColor("PRODUCT_OPTION_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                stringTranslator = stringTranslator,
            )

            CONTINUE_SELLING_OUT_OF_STOCK -> EditableBooleanColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    if (
                        resolveBrandToken(exportColumnFilters)
                            ?.let { fulfilledByFaireOutOfStockPreferencesResolver.isFulfilledByFaireBrand(it) } == true
                    ) {
                        "xlsx_bulk_uploader.continue_selling_header_fulfilled_by_faire"
                    } else {
                        "xlsx_bulk_uploader.continue_selling_header"
                    },
                ),
                identifier = CONTINUE_SELLING_OUT_OF_STOCK,
                overrideHeaderColor = getColumnColor("INVENTORY_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.continueSellingWhenOutOfStock = it },
                writeFunction = { it.continueSellingWhenOutOfStock },
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            RESTOCK_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.restock_date_header"),
                identifier = RESTOCK_DATE,
                overrideHeaderColor = getColumnColor("INVENTORY_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.restockDate = it },
                writeFunction = { it.restockDate },
                stringTranslator = stringTranslator,
            )

            INVENTORY -> {
                throw DeprecatedColumnException(
                    stringTranslator.getError(
                        "xlsx_bulk_uploader.error.deprecated_column_usage",
                        stringTranslator.get("xlsx_bulk_uploader.inventory_header"),
                    ),
                )
            }

            INVENTORY_ORIGINAL -> {
                throw DeprecatedColumnException(
                    stringTranslator.getError(
                        "xlsx_bulk_uploader.error.deprecated_column_usage",
                        stringTranslator.get("xlsx_bulk_uploader.inventory_readonly_header"),
                    ),
                )
            }

            ON_HAND_INVENTORY -> EditableIntegerColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.on_hand_inventory_header"),
                identifier = ON_HAND_INVENTORY,
                overrideHeaderColor = getColumnColor("INVENTORY_GROUP_COLOR"),
                width = null,
                overrideMandatoryOptionalTextColor = null,
                decorator = { this.inventory = it },
                writeFunction = { it.inventory },
                stringTranslator = stringTranslator,
            )

            ON_HAND_INVENTORY_ORIGINAL -> EditableIntegerColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.on_hand_inventory_readonly_header"),
                identifier = ON_HAND_INVENTORY_ORIGINAL,
                overrideHeaderColor = getColumnColor("INVENTORY_GROUP_COLOR"),
                isHidden = true,
                decorator = { this.inventoryOriginal = it },
                writeFunction = { it.inventoryOriginal },
                stringTranslator = stringTranslator,
            )

            FAIRE_MANAGED_ON_HAND -> ReadOnlyStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.faire_managed_on_hand_header"),
                identifier = FAIRE_MANAGED_ON_HAND,
                overrideHeaderColor = getColumnColor("INVENTORY_GROUP_COLOR"),
                writeFunction = { it.faireManagedOnHand?.toString() },
            )

            STYLE_CODE -> ReadOnlyStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.style_code_header"),
                identifier = STYLE_CODE,
                overrideHeaderColor = getColumnColor("PRODUCT_INFO_GROUP_COLOR"),
                writeFunction = { null },
            )

            else -> null
        }
    }

    private fun getTranslatedProductNameColumn(
        columnIndex: Int,
        @PropertyKey(resourceBundle = "strings") displayNameStringKey: String,
        identifier: ColumnIdentifier,
        localeKey: LocaleKey,
        brandToken: Token<BRAND>?,
    ): EditableStringColumn<ProductOrOptionData> {
        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get(displayNameStringKey),
            identifier = identifier,
            width = 60,
            overrideMandatoryOptionalTextColor = null,
            maxValueLength = productNameMaxLengthResolver.maxLength(brandToken),
            overrideHeaderColor = getColumnColor(
                "PRODUCT_INFO_GROUP_COLOR",
            ),
            decorator = getTranslatedProductNameColumnDecorator(localeKey = localeKey),
            writeFunction = getTranslatedProductNameColumnWriteFunction(localeKey = localeKey),
            stringTranslator = stringTranslator,
        )
    }

    private fun getTranslatedProductNameColumnDecorator(localeKey: LocaleKey): (ProductOrOptionData.(String) -> Unit) {
        // Set the un-translated name if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { this.name = it }
        }
        return { productName ->
            this.addOrUpdateProductTranslationOverride(
                InternalTranslationOverride(
                    fieldName = Product.TranslatableField.NAME.name,
                    value = productName,
                    localeKey = localeKey,
                ),
            )
        }
    }

    private fun getTranslatedProductNameColumnWriteFunction(localeKey: LocaleKey): ((ProductOrOptionData) -> String?) {
        // Return the un-translated name if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { it.name }
        }
        return { option ->
            option.getProductTranslationOverride(
                fieldName = Product.TranslatableField.NAME.name,
                localeKey = localeKey,
            )?.value
        }
    }

    private fun getTranslatedProductDescriptionColumn(
        columnIndex: Int,
        displayNameStringKey: String,
        identifier: ColumnIdentifier,
        localeKey: LocaleKey,
    ): EditableStringColumn<ProductOrOptionData> {
        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get(displayNameStringKey),
            identifier = identifier,
            width = 60,
            overrideMandatoryOptionalTextColor = null,
            maxValueLength = PRODUCT_DESCRIPTION_MAX_LENGTH,
            overrideHeaderColor = getColumnColor(
                "PRODUCT_INFO_GROUP_COLOR",
            ),
            decorator = getTranslatedProductDescriptionColumnDecorator(localeKey = localeKey),
            writeFunction = getTranslatedProductDescriptionColumnWriteFunction(localeKey = localeKey),
            stringTranslator = stringTranslator,
        )
    }

    private fun getTranslatedProductDescriptionColumnDecorator(localeKey: LocaleKey):
        (ProductOrOptionData.(String) -> Unit) {
        // Set the un-translated name if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { this.description = it }
        }
        return { productDescription ->
            this.addOrUpdateProductTranslationOverride(
                InternalTranslationOverride(
                    fieldName = Product.TranslatableField.DESCRIPTION.name,
                    value = productDescription,
                    localeKey = localeKey,
                ),
            )
        }
    }

    private fun getTranslatedProductDescriptionColumnWriteFunction(localeKey: LocaleKey):
        ((ProductOrOptionData) -> String?) {
        // Return the un-translated description if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { it.description }
        }
        return { option ->
            option.getProductTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION.name,
                localeKey = localeKey,
            )?.value
        }
    }

    protected fun getCountryOptions(): List<String> {
        val orderedCountryOptions = mutableListOf<Country>()

        // place userCountry first if it exists, then the supported retailer countries, and finally sort all remaining
        // countries alphabetically
        try {
            val country = localeKeyProvider.get().country
            if (country != null) {
                orderedCountryOptions.add(country)
            }
        } catch (_: Exception) {
        }
        val supportedCountries = settings.get(CoreInternationalSettings.SUPPORTED_COUNTRIES)
            .mapNotNull { Country.fromIsoCode(it) }
        val sanctionedCountries = settings.get(ProductEditorSetting.OFAC_SANCTIONED_COUNTRIES_MADE_IN)

        orderedCountryOptions.addAll(supportedCountries - orderedCountryOptions)
        val remainingCountries = Country.entries - sanctionedCountries - orderedCountryOptions

        return orderedCountryOptions.map { stringTranslator.getCountryName(it) } +
            remainingCountries.map { stringTranslator.getCountryName(it) }.sorted()
    }

    protected fun getReducedTaxRatesForBrand(): List<ReducedTaxRate> {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull() ?: return listOf()
        return internalBrandTaxRatesClient.getReducedRatesForBrand(brandToken)
    }

    override fun generateColumnsForExporting(
        brandToken: Token<BRAND>,
        exportColumnFilters: ExportColumnFilters,
        exportTemplateType: BulkImportTemplateType,
    ): List<ColumnDefinition<ProductOrOptionData>> {
        val filtersWithBrand = exportColumnFilters.copy(
            brandToken = exportColumnFilters.brandToken ?: brandToken,
        )
        val columns = when (exportTemplateType) {
            BulkImportTemplateType.DEFAULT -> exportColumnTemplate.getColumns(brandToken, filtersWithBrand)
            BulkImportTemplateType.WEIGHTS_AND_DIMS_COLLECTION -> weightsAndDimsExportTemplate.getColumns(
                brandToken,
                filtersWithBrand,
            )
        }
        return columns.mapIndexed { index, productColumnIdentifier ->
            getColumnDefinitionForColumnIdentifier(
                identifier = productColumnIdentifier,
                columnIndex = index,
                exportColumnFilters = filtersWithBrand,
            ) ?: throw Exception("Could not build column definition for $productColumnIdentifier")
        }
    }

    override fun generateForImporting(identifiers: List<String>): List<ColumnDefinition<ProductOrOptionData>> {
        return identifiers.mapIndexedNotNull { index, stringIdentifier ->
            ProductColumnIdentifier.from(stringIdentifier)
                ?.let { columnIdentifier ->
                    getColumnDefinitionForColumnIdentifier(
                        identifier = columnIdentifier,
                        columnIndex = index,
                        exportColumnFilters = null,
                    )
                }
        }
    }

    protected fun roundsPriceDecimals(exportColumnFilters: ExportColumnFilters?): Boolean {
        val brandToken = resolveBrandToken(exportColumnFilters) ?: return false
        return settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
    }

    protected fun resolveBrandToken(exportColumnFilters: ExportColumnFilters?): Token<BRAND>? {
        return exportColumnFilters?.brandToken
            ?: brandTokenProvider.getIfInScope()?.getOrNull()
            ?: actionScopedManuallySetBrandTokenForBulkUpload.getIfInScope()?.getOrNull()?.token
    }

    @Suppress("LongMethod")
    protected open fun maybeGetColumnDefinitionSheetValues(
        identifier: ColumnIdentifier,
        brandToken: Token<BRAND>,
    ): ColumnDefinitionSheetValues? {
        // First attempt to fetch multibound map of column definition builders
        val mappedSheetValues = maybeGetColumnDefinitionSheetValuesFromMap(brandToken, identifier)
        if (mappedSheetValues != null) return mappedSheetValues

        val productOrOptionStatuses = productOrOptionStatusTranslationProvider.get()

        return when (identifier) {
            // STATUS_V2 CONVERTED

            PRODUCT_TOKEN -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.product_token_description"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.token_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.mandatory_token_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            OPTION_STATUS -> {
                stringTranslator.get(
                    "xlsx_bulk_uploader.option_status_description",
                    productOrOptionStatuses.publishedStatusString,
                    productOrOptionStatuses.unpublishedStatusString,
                    productOrOptionStatuses.deletedStatusString,
                )
                stringTranslator.get("xlsx_bulk_uploader.product_status_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_status_valid_values",
                        productOrOptionStatuses.publishedStatusString,
                        productOrOptionStatuses.unpublishedStatusString,
                        productOrOptionStatuses.deletedStatusString,
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_published_default_subheader",
                        productOrOptionStatuses.publishedStatusString,
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            SKU -> {
                bulkUploaderLocalizedStrings.getExampleWithText("10293832")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.sku_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_value_valid"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            GTIN -> {
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.gtin_description"),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.gtin_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                )
            }

            FULFILLMENT_BARCODE -> {
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.fulfillment_barcode_description"),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.fulfillment_barcodes_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.required_if_fulfilled_by_faire_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_differ"),
                )
            }

            PRODUCT_NAME, PRODUCT_NAME_ENGLISH, PRODUCT_NAME_FRENCH, PRODUCT_NAME_GERMAN, PRODUCT_NAME_ITALIAN,
            PRODUCT_NAME_SPANISH, PRODUCT_NAME_DUTCH, PRODUCT_NAME_PORTUGUESE, PRODUCT_NAME_SWEDISH, PRODUCT_NAME_DANISH,
            PRODUCT_NAME_POLISH,
            -> getNameColumnDefinitionSheetValues(identifier, brandToken)

            PRODUCT_DESCRIPTION -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description",
                descriptionExampleLocaleKey = LocaleKey.ENGLISH,
            )

            PRODUCT_DESCRIPTION_ENGLISH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_english",
                descriptionExampleLocaleKey = LocaleKey.ENGLISH,
            )

            PRODUCT_DESCRIPTION_FRENCH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_french",
                descriptionExampleLocaleKey = LocaleKey.FRENCH,
            )

            PRODUCT_DESCRIPTION_GERMAN -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_german",
                descriptionExampleLocaleKey = LocaleKey.GERMAN,
            )

            PRODUCT_DESCRIPTION_ITALIAN -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_italian",
                descriptionExampleLocaleKey = LocaleKey.ITALIAN,
            )

            PRODUCT_DESCRIPTION_SPANISH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_spanish",
                descriptionExampleLocaleKey = LocaleKey.SPANISH,
            )

            PRODUCT_DESCRIPTION_DUTCH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_dutch",
                descriptionExampleLocaleKey = LocaleKey.DUTCH,
            )

            PRODUCT_DESCRIPTION_PORTUGUESE -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_portuguese",
                descriptionExampleLocaleKey = LocaleKey.PORTUGUESE,
            )

            PRODUCT_DESCRIPTION_SWEDISH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_swedish",
                descriptionExampleLocaleKey = LocaleKey.SWEDISH,
            )

            PRODUCT_DESCRIPTION_DANISH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_danish",
                descriptionExampleLocaleKey = LocaleKey.DANISH,
            )

            PRODUCT_DESCRIPTION_POLISH -> getDescriptionColumnDefinitionSheetValues(
                descriptionTextStringKey = "xlsx_bulk_uploader.description_description_polish",
                descriptionExampleLocaleKey = LocaleKey.POLISH,
            )

            OPTION_1_NAME -> {
                stringTranslator.get("xlsx_bulk_uploader.option_type_1_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_1_name_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_1_name_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            OPTION_1_VALUE -> {
                stringTranslator.get("xlsx_bulk_uploader.option_1_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_1_value_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_1_value_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.mandatory_option_1_value_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            OPTION_2_NAME -> {
                stringTranslator.get("xlsx_bulk_uploader.option_type_2_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_2_name_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_2_name_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            OPTION_2_VALUE -> {
                stringTranslator.get("xlsx_bulk_uploader.option_2_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_2_value_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_value_valid"),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.mandatory_option_2_value_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            OPTION_3_NAME -> {
                stringTranslator.get("xlsx_bulk_uploader.option_type_3_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_3_name_description",
                    ),
                    validValuesText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_3_name_valid_values",
                        bulkUploaderLocalizedStrings.getSize(),
                        bulkUploaderLocalizedStrings.getPrepack(),
                        bulkUploaderLocalizedStrings.getMultipleSize(),
                    ),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            OPTION_3_VALUE -> {
                stringTranslator.get("xlsx_bulk_uploader.option_3_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.option_3_value_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_3_value_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.mandatory_option_3_value_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            USD_PRICE_WHOLESALE, CAD_PRICE_WHOLESALE, GBP_PRICE_WHOLESALE, EUR_PRICE_WHOLESALE, AUD_PRICE_WHOLESALE, MXN_PRICE_WHOLESALE,
            USD_PRICE_RETAIL, CAD_PRICE_RETAIL, GBP_PRICE_RETAIL, EUR_PRICE_RETAIL, AUD_PRICE_RETAIL, MXN_PRICE_RETAIL,
            -> getCurrencyColumnDefinitionValues(identifier, brandToken)

            REDUCED_TAX_RATE -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get(
                    "xlsx_bulk_uploader.reduced_vat_description",
                    getDefaultTaxRatePercent(),
                ),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            USD_TESTER_PRICE -> getColumDefinitionForTesterPrice("USD")

            CAD_TESTER_PRICE -> getColumDefinitionForTesterPrice("CAD")

            GBP_TESTER_PRICE -> getColumDefinitionForTesterPrice("GBP")

            EUR_TESTER_PRICE -> getColumDefinitionForTesterPrice("EUR")

            AUD_TESTER_PRICE -> getColumDefinitionForTesterPrice("AUD")

            MXN_TESTER_PRICE -> getColumDefinitionForTesterPrice("MXN")

            OPTION_IMAGE -> getOptionImageColumnDefinitionValues(brandToken)

            PRODUCT_IMAGES -> getProductImagesColumnDefinitionValues(brandToken)

            PRODUCT_IMAGES_FOR_VALIDATION -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get(
                    "xlsx_bulk_uploader.product_images_description",
                ),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.image_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.mandatory_one_row_subheader",
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                exampleText = stringTranslator.get(
                    "xlsx_bulk_uploader.product_images_example",
                ),
            )

            FABRIC_CONTENT -> {
                bulkUploaderLocalizedStrings.getExampleWithText(
                    stringTranslator.get("xlsx_bulk_uploader.fabric_content_example"),
                )
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.fabric_content_description"),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.fabric_content_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            MADE_IN_COUNTRY -> {
                stringTranslator.get("xlsx_bulk_uploader.made_in_country_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.country_description",
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            PREORDERABLE -> {
                bulkUploaderLocalizedStrings.getExampleTrueOrFalse(true)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.preorder_description",
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " +
                        bulkUploaderLocalizedStrings.getFalse(),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            SHIP_BY_START_DATE -> {
                bulkUploaderLocalizedStrings.getExampleWithText("2023-09-30")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.preorder_ship_by_start_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.ship_by_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.mandatory_preorder_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            SHIP_BY_END_DATE -> {
                bulkUploaderLocalizedStrings.getExampleWithText("2023-12-31")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.preorder_ship_by_end_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.ship_by_end_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_preorder_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            ORDER_BY_DATE -> {
                bulkUploaderLocalizedStrings.getExampleWithText("2023-08-01")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.preorder_order_by_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.order_by_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_preorder_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            KEEP_ACTIVE_PAST_ORDER_BY_DATE -> {
                stringTranslator.get("xlsx_bulk_uploader.sell_after_description")
                stringTranslator.get(
                    "xlsx_bulk_uploader.optional_moq_type_subheader",
                    bulkUploaderLocalizedStrings.getFalse(),
                )
                bulkUploaderLocalizedStrings.getExampleTrueOrFalse(true)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.keep_active_description",
                        bulkUploaderLocalizedStrings.getTrue(),
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " +
                        bulkUploaderLocalizedStrings.getFalse(),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_preorder_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            HAS_CUSTOMIZATION -> {
                stringTranslator.get("xlsx_bulk_uploader.customizable_description")
                stringTranslator.get("xlsx_bulk_uploader.optional_subheader")
                bulkUploaderLocalizedStrings.getExampleTrueOrFalse(true)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.has_customization_description",
                        bulkUploaderLocalizedStrings.getTrue(),
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " +
                        bulkUploaderLocalizedStrings.getFalse(),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_unspecified_default_subheader",
                        bulkUploaderLocalizedStrings.getFalse(),
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            CUSTOMIZATION_INSTRUCTIONS -> {
                stringTranslator.get("xlsx_bulk_uploader.customization_instructions_example")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.customization_instructions_description",
                    ),
                    validValuesText = stringTranslator.get(
                        "xlsx_bulk_uploader.customization_instructions_valid_values",
                        mapOf("maxLength" to ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS_MAX_LENGTH.toString()),
                    ),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            CUSTOMIZATION_INPUT_REQUIRED -> {
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        key = "xlsx_bulk_uploader.customization_input_required_description",
                        bulkUploaderLocalizedStrings.getTrue(),
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " + bulkUploaderLocalizedStrings.getFalse(),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_unspecified_default_subheader",
                        bulkUploaderLocalizedStrings.getFalse(),
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                )
            }

            CUSTOMIZATION_INPUT_LIMIT -> {
                bulkUploaderLocalizedStrings.getExampleWithText("200")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.customization_input_limit_description",
                    ),
                    validValuesText = stringTranslator.get(
                        "xlsx_bulk_uploader.customization_char_limit_valid_values",
                        mapOf("maxCharLimit" to ProductColumnIdentifier.CUSTOMIZATION_CHAR_LIMIT_MAX.toString()),
                    ),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.mandatory_customization_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            CUSTOMIZATION_MOQ -> {
                bulkUploaderLocalizedStrings.getExampleWithText("6")
                val mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.optional_unspecified_default_subheader",
                    stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
                )
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.customization_moq_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.customization_moq_valid_values"),
                    mandatoryOrOptionalText = mandatoryOrOptionalText,
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            USD_CUSTOMIZATION_CHARGE -> getColumDefinitionForCustomizationPrice("USD")

            CAD_CUSTOMIZATION_CHARGE -> getColumDefinitionForCustomizationPrice("CAD")

            GBP_CUSTOMIZATION_CHARGE -> getColumDefinitionForCustomizationPrice("GBP")

            EUR_CUSTOMIZATION_CHARGE -> getColumDefinitionForCustomizationPrice("EUR")

            AUD_CUSTOMIZATION_CHARGE -> getColumDefinitionForCustomizationPrice("AUD")

            MXN_CUSTOMIZATION_CHARGE -> getColumDefinitionForCustomizationPrice("MXN")

            BEST_SELLER -> {
                bulkUploaderLocalizedStrings.getExampleTrueOrFalse(true)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.best_seller_description",
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " +
                        bulkUploaderLocalizedStrings.getFalse(),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_unspecified_default_subheader",
                        bulkUploaderLocalizedStrings.getFalse(),
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            TARIFF_CODE -> {
                stringTranslator.get(
                    "xlsx_bulk_uploader.tariff_code_description_v2",
                    "https://uscensus.prod.3ceonline.com/ui/",
                )
                bulkUploaderLocalizedStrings.getExampleWithText("7117.19")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.tarrif_description", "7117.19"),
                    validValuesText = stringTranslator.get(
                        "xlsx_bulk_uploader.tariff_valid_values",
                        "https://uscensus.prod.3ceonline.com/ui/",
                    ),
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            CONTINUE_SELLING_OUT_OF_STOCK -> {
                stringTranslator.get("xlsx_bulk_uploader.continue_selling_description_v2")
                stringTranslator.get(
                    "xlsx_bulk_uploader.optional_moq_type_subheader",
                    bulkUploaderLocalizedStrings.getFalse(),
                )
                bulkUploaderLocalizedStrings.getExampleTrueOrFalse(true)
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        if (fulfilledByFaireOutOfStockPreferencesResolver.isFulfilledByFaireBrand(brandToken)) {
                            "xlsx_bulk_uploader.continue_selling_description_fulfilled_by_faire_v2"
                        } else {
                            "xlsx_bulk_uploader.continue_selling_description"
                        },
                        bulkUploaderLocalizedStrings.getFalse(),
                    ),
                    validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " + bulkUploaderLocalizedStrings.getFalse(),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                    exampleText = null,
                )
            }

            RESTOCK_DATE -> {
                bulkUploaderLocalizedStrings.getExampleWithText("2023-12-31")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.restock_date_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.restock_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            ON_HAND_INVENTORY -> {
                bulkUploaderLocalizedStrings.getExampleWithText("25")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get(
                        "xlsx_bulk_uploader.on_hand_inventory_description",
                    ),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.inventory_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            ON_HAND_INVENTORY_ORIGINAL -> {
                bulkUploaderLocalizedStrings.getExampleWithText("25")
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.on_hand_inventory_readonly_description"),
                    validValuesText = "",
                    mandatoryOrOptionalText = stringTranslator.get(
                        "xlsx_bulk_uploader.optional_subheader",
                    ),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                    exampleText = null,
                )
            }

            FAIRE_MANAGED_ON_HAND -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.faire_managed_on_hand_description"),
                validValuesText = "",
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                exampleText = null,
            )

            else -> null
        }
    }

    private fun getColumDefinitionForCustomizationPrice(currencySymbol: String): ColumnDefinitionSheetValues {
        val defaultCustomizationCharge = bulkUploaderLocalizedStrings.getDefaultCustomizationCharge(
            currencyUnit = CurrencyUnit.of(currencySymbol),
        )
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.customization_charge_description_v2"),
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.customization_charge_valid_values_v2",
                defaultCustomizationCharge,
            ),
            mandatoryOrOptionalText = stringTranslator.get(
                "xlsx_bulk_uploader.optional_unspecified_default_subheader",
                defaultCustomizationCharge,
            ),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }

    private fun getColumDefinitionForTesterPrice(currencySymbol: String): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get(
                "xlsx_bulk_uploader.tester_description_currency",
                currencySymbol,
                bulkUploaderLocalizedStrings.getMoneyText(0, CurrencyUnit.of(currencySymbol), localeKeyProvider.get()),
            ),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.tester_price_valid_values"),
            mandatoryOrOptionalText = stringTranslator.get(
                "xlsx_bulk_uploader.optional_tester_subheader",
            ),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }

    private fun getNameColumnDefinitionSheetValues(
        columnIdentifier: ColumnIdentifier,
        brandToken: Token<BRAND>,
    ): ColumnDefinitionSheetValues {
        val nameTextStringKey = when (columnIdentifier) {
            PRODUCT_NAME -> "xlsx_bulk_uploader.product_name_description"
            PRODUCT_NAME_ENGLISH -> "xlsx_bulk_uploader.product_name_description_english"
            PRODUCT_NAME_FRENCH -> "xlsx_bulk_uploader.product_name_description_french"
            PRODUCT_NAME_GERMAN -> "xlsx_bulk_uploader.product_name_description_german"
            PRODUCT_NAME_ITALIAN -> "xlsx_bulk_uploader.product_name_description_italian"
            PRODUCT_NAME_SPANISH -> "xlsx_bulk_uploader.product_name_description_spanish"
            PRODUCT_NAME_DUTCH -> "xlsx_bulk_uploader.product_name_description_dutch"
            PRODUCT_NAME_PORTUGUESE -> "xlsx_bulk_uploader.product_name_description_portuguese"
            PRODUCT_NAME_SWEDISH -> "xlsx_bulk_uploader.product_name_description_swedish"
            PRODUCT_NAME_DANISH -> "xlsx_bulk_uploader.product_name_description_danish"
            PRODUCT_NAME_POLISH -> "xlsx_bulk_uploader.product_name_description_polish"
            else -> throw IllegalStateException("$columnIdentifier is not a product description column identifier")
        }

        val keyColumns = setOf(keyColumnProvider.get(), keyColumnProvider.getFallback())
        val mandatoryOrOptionalText = if (columnIdentifier in keyColumns) {
            stringTranslator.get(
                "xlsx_bulk_uploader.mandatory_subheader",
            )
        } else {
            stringTranslator.get("xlsx_bulk_uploader.optional_subheader")
        }

        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get(nameTextStringKey),
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.product_name_valid_values",
                mapOf("maxLength" to productNameMaxLengthResolver.maxLength(brandToken)),
            ),
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }

    private fun getDescriptionColumnDefinitionSheetValues(
        descriptionTextStringKey: String,
        descriptionExampleLocaleKey: LocaleKey,
    ): ColumnDefinitionSheetValues {
        val mandatoryOrOptionalText = "xlsx_bulk_uploader.optional_subheader"
        stringTranslator.get(
            descriptionExampleLocaleKey,
            "xlsx_bulk_uploader.description_example",
        )
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get(descriptionTextStringKey),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.description_valid_values"),
            mandatoryOrOptionalText = stringTranslator.get(mandatoryOrOptionalText),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }

    private fun getCurrencyColumnColor(): ColumnHeaderColor {
        return getColumnColor("PRODUCT_OPTION_GROUP_COLOR")
    }

    private fun getCurrencyHeaderTextColor(): XlsxColorType? {
        return OPT_HEADER_TEXT_COLOR
    }

    private fun getCurrencyColumnDefinitionValues(
        columnIdentifier: ColumnIdentifier,
        brandToken: Token<BRAND>,
    ): ColumnDefinitionSheetValues {
        val enforceRetailPricingParity = settings.get(brandToken, RETAIL_PRICING_PARITY_ENFORCEMENT_220822)
        val brandCurrency = bulkProductBrandCurrencyCalculator.get()
        val columnCurrency = when (columnIdentifier) {
            USD_PRICE_WHOLESALE, USD_PRICE_RETAIL -> USD
            CAD_PRICE_WHOLESALE, CAD_PRICE_RETAIL -> CAD
            GBP_PRICE_WHOLESALE, GBP_PRICE_RETAIL -> GBP
            EUR_PRICE_WHOLESALE, EUR_PRICE_RETAIL -> EUR
            AUD_PRICE_WHOLESALE, AUD_PRICE_RETAIL -> AUD
            MXN_PRICE_WHOLESALE, MXN_PRICE_RETAIL -> MXN
            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
        }
        // MXN columns always use the MXN-specific copy, including for MXN-shop brands.
        val descriptionText = if (
            brandCurrency == columnCurrency && columnCurrency != MXN
        ) {
            when (columnIdentifier) {
                USD_PRICE_WHOLESALE,
                CAD_PRICE_WHOLESALE,
                GBP_PRICE_WHOLESALE,
                EUR_PRICE_WHOLESALE,
                AUD_PRICE_WHOLESALE,
                ->
                    stringTranslator.get(
                        "xlsx_bulk_uploader.pricing_policy_awareness_wholesale_description",
                    )

                USD_PRICE_RETAIL,
                CAD_PRICE_RETAIL,
                GBP_PRICE_RETAIL,
                EUR_PRICE_RETAIL,
                AUD_PRICE_RETAIL,
                ->
                    if (enforceRetailPricingParity) {
                        stringTranslator.get(
                            "xlsx_bulk_uploader.pricing_policy_awareness_retail_description",
                        )
                    } else {
                        stringTranslator.get(
                            "xlsx_bulk_uploader.pricing_policy_suggestion_retail_description",
                        )
                    }

                else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
            }
        } else {
            when (columnIdentifier) {
                USD_PRICE_WHOLESALE,
                CAD_PRICE_WHOLESALE,
                GBP_PRICE_WHOLESALE,
                EUR_PRICE_WHOLESALE,
                AUD_PRICE_WHOLESALE,
                MXN_PRICE_WHOLESALE,
                ->
                    stringTranslator.get("xlsx_bulk_uploader.generic_currency_wholesale_description_v2", columnCurrency)

                USD_PRICE_RETAIL,
                CAD_PRICE_RETAIL,
                GBP_PRICE_RETAIL,
                EUR_PRICE_RETAIL,
                AUD_PRICE_RETAIL,
                MXN_PRICE_RETAIL,
                ->
                    stringTranslator.get("xlsx_bulk_uploader.generic_currency_retail_description_v2", columnCurrency)

                else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
            }
            when (columnIdentifier) {
                USD_PRICE_WHOLESALE -> stringTranslator.get("xlsx_bulk_uploader.usd_wholesale_description")
                USD_PRICE_RETAIL -> stringTranslator.get("xlsx_bulk_uploader.usd_retail_description")
                CAD_PRICE_WHOLESALE -> stringTranslator.get("xlsx_bulk_uploader.cad_wholesale_description")
                CAD_PRICE_RETAIL -> stringTranslator.get("xlsx_bulk_uploader.cad_retail_description")
                GBP_PRICE_WHOLESALE -> stringTranslator.get("xlsx_bulk_uploader.gbp_wholesale_description")
                GBP_PRICE_RETAIL -> stringTranslator.get("xlsx_bulk_uploader.gbp_retail_description")
                EUR_PRICE_WHOLESALE -> stringTranslator.get("xlsx_bulk_uploader.eur_wholesale_description")
                EUR_PRICE_RETAIL -> stringTranslator.get("xlsx_bulk_uploader.eur_retail_description")
                AUD_PRICE_WHOLESALE -> stringTranslator.get("xlsx_bulk_uploader.aud_wholesale_description")
                AUD_PRICE_RETAIL -> stringTranslator.get("xlsx_bulk_uploader.aud_retail_description")
                MXN_PRICE_WHOLESALE -> stringTranslator.get("xlsx_bulk_uploader.mxn_wholesale_description")
                MXN_PRICE_RETAIL -> stringTranslator.get("xlsx_bulk_uploader.mxn_retail_description")
                else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
            }
        }

        val validValuesText = when (columnIdentifier) {
            USD_PRICE_WHOLESALE,
            CAD_PRICE_WHOLESALE,
            GBP_PRICE_WHOLESALE,
            EUR_PRICE_WHOLESALE,
            AUD_PRICE_WHOLESALE,
            MXN_PRICE_WHOLESALE,
            -> stringTranslator.get(
                "xlsx_bulk_uploader.wholesale_valid_values",
                bulkUploaderLocalizedStrings.getWholeSalePriceGreaterThan(columnCurrency),
            )

            USD_PRICE_RETAIL,
            CAD_PRICE_RETAIL,
            GBP_PRICE_RETAIL,
            EUR_PRICE_RETAIL,
            AUD_PRICE_RETAIL,
            MXN_PRICE_RETAIL,
            -> stringTranslator.get(
                "xlsx_bulk_uploader.retail_valid_values",
                bulkUploaderLocalizedStrings.getRetailPriceMinMultipleOfWholesale(brandToken),
                bulkUploaderLocalizedStrings.getRetailPriceMaxMultipleOfWholesale(brandToken),
                bulkUploaderLocalizedStrings.getMaxRetailPrice(columnCurrency),
            )

            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
        }

        val mandatoryOrOptionalText = if (brandCurrency == columnCurrency) {
            stringTranslator.get(
                "xlsx_bulk_uploader.mandatory_subheader",
            )
        } else {
            stringTranslator.get("xlsx_bulk_uploader.optional_subheader")
        }

        val moneyValue: Long = when (columnIdentifier) {
            USD_PRICE_WHOLESALE,
            CAD_PRICE_WHOLESALE,
            GBP_PRICE_WHOLESALE,
            EUR_PRICE_WHOLESALE,
            AUD_PRICE_WHOLESALE,
            MXN_PRICE_WHOLESALE,
            -> 75_00
            USD_PRICE_RETAIL,
            CAD_PRICE_RETAIL,
            GBP_PRICE_RETAIL,
            EUR_PRICE_RETAIL,
            AUD_PRICE_RETAIL,
            MXN_PRICE_RETAIL,
            -> 150_00
            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
        }

        return ColumnDefinitionSheetValues(
            descriptionText = descriptionText,
            validValuesText = validValuesText,
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
            exampleText = bulkUploaderLocalizedStrings.getExampleMoney(moneyValue, columnCurrency),
        )
    }

    // TODO(agith.y) check to see if definitions can be shared with ProductVariationManager.getDefaultProductVariations()
    protected fun getLocalizedOptionNames(): List<String> {
        return (
            bulkUploaderLocalizedStrings.getDefaultProductVariations() + listOf(
                bulkUploaderLocalizedStrings.getPrepack(),
                bulkUploaderLocalizedStrings.getMultipleSize(),
                bulkUploaderLocalizedStrings.getMultipleColor(),
            )
            ).distinct().sorted()
    }

    fun getColumnDefinitionSheetValues(
        identifier: ColumnIdentifier,
        brandToken: Token<BRAND>,
    ): ColumnDefinitionSheetValues {
        return maybeGetColumnDefinitionSheetValues(identifier, brandToken)
            ?: throw Exception("Did not find column definition for $identifier")
    }

    private fun getOptionImageColumnDefinitionValues(brandToken: Token<BRAND>): ColumnDefinitionSheetValues {
        val mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader")
        val canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ")
        if (!usesLlmBulkUploadImageCopy(brandToken)) {
            return ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.option_image_description"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.image_valid_values"),
                mandatoryOrOptionalText = mandatoryOrOptionalText,
                canDifferAcrossOptionsText = canDifferAcrossOptionsText,
                exampleText = null,
            )
        }
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.option_image_description_v3"),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.image_valid_values_v2"),
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = canDifferAcrossOptionsText,
            exampleText = null,
        )
    }

    private fun getProductImagesColumnDefinitionValues(brandToken: Token<BRAND>): ColumnDefinitionSheetValues {
        val exampleText = stringTranslator.get("xlsx_bulk_uploader.product_images_example")
        if (!usesLlmBulkUploadImageCopy(brandToken)) {
            return ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.product_images_description"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.product_images_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.product_images_mandatory_one_row_subheader",
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.product_images_values_may_differ"),
                exampleText = exampleText,
            )
        }
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.product_images_description_v2"),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.product_images_valid_values_v2"),
            mandatoryOrOptionalText = stringTranslator.get(
                "xlsx_bulk_uploader.product_images_recommended_one_row_subheader",
            ),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.product_images_values_may_differ_v2"),
            exampleText = exampleText,
        )
    }

    private fun usesLlmBulkUploadImageCopy(brandToken: Token<BRAND>): Boolean {
        return settings.get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) &&
            settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
    }

    private fun getLocalizedOptionStatusValues(): List<String> {
        val productOrOptionStatuses = productOrOptionStatusTranslationProvider.get()

        return listOf(
            productOrOptionStatuses.publishedStatusString,
            productOrOptionStatuses.unpublishedStatusString,
            productOrOptionStatuses.deletedStatusString,
        )
    }

    protected fun getDefaultTaxRatePercent(): Double {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull() ?: return 0.0

        val brandCountry = internalBrandTaxRatesClient.getApplicableTaxCountryForBrand(brandToken)
        return (vatUtils.getVatRateOrNull(brandCountry, address = null) ?: 0.0) * 100
    }

    protected fun shouldHidePriceColumn(identifier: ColumnIdentifier, brandCurrency: CurrencyUnit): Boolean {
        return when (identifier) {
            USD_PRICE_WHOLESALE,
            USD_PRICE_RETAIL,
            -> brandCurrency != USD

            USD_TESTER_PRICE,
            -> brandCurrency != USD

            USD_CUSTOMIZATION_CHARGE,
            -> brandCurrency != USD

            CAD_PRICE_WHOLESALE,
            CAD_PRICE_RETAIL,
            CAD_TESTER_PRICE,
            CAD_CUSTOMIZATION_CHARGE,
            -> brandCurrency != CAD

            GBP_PRICE_WHOLESALE,
            GBP_PRICE_RETAIL,
            GBP_TESTER_PRICE,
            GBP_CUSTOMIZATION_CHARGE,
            -> brandCurrency != GBP

            EUR_PRICE_WHOLESALE,
            EUR_PRICE_RETAIL,
            EUR_TESTER_PRICE,
            EUR_CUSTOMIZATION_CHARGE,
            -> brandCurrency != EUR

            AUD_PRICE_WHOLESALE,
            AUD_PRICE_RETAIL,
            AUD_TESTER_PRICE,
            AUD_CUSTOMIZATION_CHARGE,
            -> brandCurrency != AUD

            MXN_PRICE_WHOLESALE,
            MXN_PRICE_RETAIL,
            MXN_TESTER_PRICE,
            MXN_CUSTOMIZATION_CHARGE,
            -> brandCurrency != MXN

            else -> throw IllegalStateException("Not a price column")
        }
    }

    companion object {
        const val PRODUCT_NAME_MAX_LENGTH = NAME_MAX_LENGTH
        const val MAX_DESCRIPTION_LENGTH = 10000 // Enforced in brand portal UI not DB constraint
        const val PRODUCT_TOKEN_LENGTH = 12 // Enforced because token can be used as Chunk identifier
        const val PRODUCT_IMAGES_DELIMITER = " "

        // UI enforces 1000 characters and the BE truncates using Descriptions.truncate functions
        // 3000 allows for some buffer and the downstream system will take care of truncation
        const val PRODUCT_DESCRIPTION_MAX_LENGTH = 3000

        val priceCurrencyColumns = listOf(
            CurrencyToColumns(
                currencyUnit = USD,
                wholesalePrice = USD_PRICE_WHOLESALE,
                retailPrice = USD_PRICE_RETAIL,
                testerPrice = USD_TESTER_PRICE,
                customizationCharge = USD_CUSTOMIZATION_CHARGE,
            ),
            CurrencyToColumns(
                currencyUnit = CAD,
                wholesalePrice = CAD_PRICE_WHOLESALE,
                retailPrice = CAD_PRICE_RETAIL,
                testerPrice = CAD_TESTER_PRICE,
                customizationCharge = CAD_CUSTOMIZATION_CHARGE,
            ),
            CurrencyToColumns(
                currencyUnit = GBP,
                wholesalePrice = GBP_PRICE_WHOLESALE,
                retailPrice = GBP_PRICE_RETAIL,
                testerPrice = GBP_TESTER_PRICE,
                customizationCharge = GBP_CUSTOMIZATION_CHARGE,
            ),
            CurrencyToColumns(
                currencyUnit = EUR,
                wholesalePrice = EUR_PRICE_WHOLESALE,
                retailPrice = EUR_PRICE_RETAIL,
                testerPrice = EUR_TESTER_PRICE,
                customizationCharge = EUR_CUSTOMIZATION_CHARGE,
            ),
            CurrencyToColumns(
                currencyUnit = AUD,
                wholesalePrice = AUD_PRICE_WHOLESALE,
                retailPrice = AUD_PRICE_RETAIL,
                testerPrice = AUD_TESTER_PRICE,
                customizationCharge = AUD_CUSTOMIZATION_CHARGE,
            ),
            CurrencyToColumns(
                currencyUnit = MXN,
                wholesalePrice = MXN_PRICE_WHOLESALE,
                retailPrice = MXN_PRICE_RETAIL,
                testerPrice = MXN_TESTER_PRICE,
                customizationCharge = MXN_CUSTOMIZATION_CHARGE,
            ),
        )

        data class CurrencyToColumns(
            val currencyUnit: CurrencyUnit,
            val wholesalePrice: ProductColumnIdentifier,
            val retailPrice: ProductColumnIdentifier,
            val testerPrice: ProductColumnIdentifier,
            val customizationCharge: ProductColumnIdentifier,
        )
    }

    // Color for column headers in product sheet
    private fun getColumnColor(key: String): ColumnHeaderColor {
        return columColorDefinitionsV1.getValue(key)
    }
}

internal data class ColumnDefinitionSheetValues(
    val descriptionText: String,
    val validValuesText: String,
    val mandatoryOrOptionalText: String,
    val canDifferAcrossOptionsText: String,
    val exampleText: String? = null,
)

private fun ReducedTaxRate.toSheetKey(): String {
    val decimalFormat = DecimalFormat("#.#")
    return "${decimalFormat.format(rate * 100)}%"
}

private fun List<ReducedTaxRate>.getFromSheetKey(key: String): ReducedTaxRate? {
    if (key.isBlank()) return null
    val keyRate = key.trimEnd('%').toDouble() / 100.0
    return this.firstOrNull { abs(it.rate - keyRate) < TAX_RATE_EPSILON }
}

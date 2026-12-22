package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FABRIC_CONTENT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PREORDERABLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES_FOR_VALIDATION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.SMALL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.WIDE_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.ColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.OnboardingColumns
import com.faire.catalogs.bulk_products.export_column_templates.service.ValidationOnlyColumnExportTemplate
import com.faire.catalogs.bulk_products.export_column_templates.service.WeightsAndDimsExportTemplate
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants.MXN
import com.faire.core.session.CurrentUser
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionDatabaseConstraints.BRAND_CODE_MAX_LENGTH
import com.faire.product.ProductVariationMapDatabaseConstraints.ENTRY_NAME_MAX_LENGTH
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.FaireMoney
import com.faire.settings.Settings
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.EditableDateColumn
import com.faire.xlsx.columns.EditableIntegerColumn
import com.faire.xlsx.columns.EditablePriceColumn
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import java.text.DecimalFormat
import java.util.Optional
import kotlin.math.abs

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

private const val TAX_RATE_EPSILON = 0.0001

@Singleton
internal class BulkProductsValidationOnlyColumnSetGeneratorV2 @Inject constructor(
    stringTranslator: StringTranslator,
    productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider,
    productOrOptionStatusesConverter: ProductOrOptionStatusConverter,
    bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    @CurrentUser localeKeyProvider: ActionScoped<LocaleKey>,
    private val moneyFormatter: MoneyFormatter,
    private val clock: Clock,
    private val bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
    internalBrandTaxRatesClient: InternalBrandTaxRatesClient,
    brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    actionScopedManuallySetBrandTokenForBulkUpload: ActionScoped<Optional<ManuallySetBrandTokenForBulkUpload>>,
    settings: Settings,
    productNameMaxLengthResolver: ProductNameMaxLengthResolver,
    keyColumnProvider: KeyColumnProvider,
    @OnboardingColumns
    onboardingColumnDefinitionBuilders: Map<ProductColumnIdentifier, ColumnDefinitionBuilder<ProductOrOptionData>>,
    validationOnlyColumnExportTemplate: ValidationOnlyColumnExportTemplate,
    weightsAndDimsExportTemplate: WeightsAndDimsExportTemplate,
    fulfilledByFaireOutOfStockPreferencesResolver: FulfilledByFaireOutOfStockPreferencesResolver,
) : BrandBulkProductsColumnSetGenerator(
    stringTranslator,
    productOrOptionStatusTranslationProvider,
    productOrOptionStatusesConverter,
    bulkUploaderLocalizedStrings,
    localeKeyProvider,
    internalBrandTaxRatesClient,
    brandTokenProvider,
    actionScopedManuallySetBrandTokenForBulkUpload,
    settings,
    productNameMaxLengthResolver,
    keyColumnProvider,
    bulkProductBrandCurrencyCalculator,
    onboardingColumnDefinitionBuilders,
    validationOnlyColumnExportTemplate,
    weightsAndDimsExportTemplate,
    fulfilledByFaireOutOfStockPreferencesResolver,
) {
    override fun getColumnDefinitionForColumnIdentifier(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData>? {
        // First attempt to fetch multibound map of column definition builders
        val mappedColumnDefinition = maybeGetColumnDefinitionFromMap(identifier, columnIndex, exportColumnFilters)
        if (mappedColumnDefinition != null) return mappedColumnDefinition

        val brandCurrency = bulkProductBrandCurrencyCalculator.get(useCountryCurrency = true)

        return when (identifier) {
            PRODUCT_IMAGES_FOR_VALIDATION -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.product_images_for_validation_header"),
                identifier = PRODUCT_IMAGES_FOR_VALIDATION,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                decorator = { this.productImages = it.split(PRODUCT_IMAGES_DELIMITER).toMutableList() },
                writeFunction = { it.productImages.joinToString(separator = PRODUCT_IMAGES_DELIMITER) },
                stringTranslator = stringTranslator,
            )

            USD_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                    CurrencyUnit.USD.code,
                ),
                identifier = USD_PRICE_WHOLESALE,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.USD,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.USD),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.USD),
                currencyUnit = CurrencyUnit.USD,
                decorator = { this.wholesalePrice = it },
                writeFunction = { it.wholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            USD_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                    CurrencyUnit.USD.code,
                ),
                identifier = USD_PRICE_RETAIL,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.USD,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.USD),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.USD),
                currencyUnit = CurrencyUnit.USD,
                decorator = { this.retailPrice = it },
                writeFunction = { it.retailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            CAD_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                    CurrencyUnit.CAD.code,
                ),
                identifier = CAD_PRICE_WHOLESALE,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.CAD,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.CAD),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.CAD),
                currencyUnit = CurrencyUnit.CAD,
                decorator = { this.canadianWholesalePrice = it },
                writeFunction = { it.canadianWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            CAD_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                    CurrencyUnit.CAD.code,
                ),
                identifier = CAD_PRICE_RETAIL,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.CAD,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.CAD),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.CAD),
                currencyUnit = CurrencyUnit.CAD,
                decorator = { this.canadianRetailPrice = it },
                writeFunction = { it.canadianRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            GBP_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                    CurrencyUnit.GBP.code,
                ),
                identifier = GBP_PRICE_WHOLESALE,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.GBP,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.GBP),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.GBP),
                currencyUnit = CurrencyUnit.GBP,
                decorator = { this.ukWholesalePrice = it },
                writeFunction = { it.ukWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            GBP_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                    CurrencyUnit.GBP.code,
                ),
                identifier = GBP_PRICE_RETAIL,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.GBP,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.GBP),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.GBP),
                currencyUnit = CurrencyUnit.GBP,
                decorator = { this.ukRetailPrice = it },
                writeFunction = { it.ukRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            EUR_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                    CurrencyUnit.EUR.code,
                ),
                identifier = EUR_PRICE_WHOLESALE,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.EUR,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.EUR),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.EUR),
                currencyUnit = CurrencyUnit.EUR,
                decorator = { this.euWholesalePrice = it },
                writeFunction = { it.euWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            EUR_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                    CurrencyUnit.EUR.code,
                ),
                identifier = EUR_PRICE_RETAIL,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.EUR,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.EUR),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.EUR),
                currencyUnit = CurrencyUnit.EUR,
                decorator = { this.euRetailPrice = it },
                writeFunction = { it.euRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            AUD_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                    CurrencyUnit.AUD.code,
                ),
                identifier = AUD_PRICE_WHOLESALE,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.AUD,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.AUD),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.AUD),
                currencyUnit = CurrencyUnit.AUD,
                decorator = { this.australianWholesalePrice = it },
                writeFunction = { it.australianWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            AUD_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                    CurrencyUnit.AUD.code,
                ),
                identifier = AUD_PRICE_RETAIL,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != CurrencyUnit.AUD,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.AUD),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, CurrencyUnit.AUD),
                currencyUnit = CurrencyUnit.AUD,
                decorator = { this.australianRetailPrice = it },
                writeFunction = { it.australianRetailPrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            MXN_PRICE_WHOLESALE -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                    MXN.code,
                ),
                identifier = MXN_PRICE_WHOLESALE,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != MXN,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, MXN),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, MXN),
                currencyUnit = MXN,
                decorator = { this.mexicanWholesalePrice = it },
                writeFunction = { it.mexicanWholesalePrice },
                stringTranslator = stringTranslator,
                roundsToCurrencyDecimals = roundsPriceDecimals(exportColumnFilters),
            )

            MXN_PRICE_RETAIL -> EditablePriceColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                    MXN.code,
                ),
                identifier = MXN_PRICE_RETAIL,
                width = SMALL_COLUMN_WIDTH,
                isHidden = brandCurrency != MXN,
                overrideHeaderColor = getColorForCurrencyAndColumn(brandCurrency, MXN),
                overrideMandatoryOptionalTextColor = getTextColorForCurrencyAndColumn(brandCurrency, MXN),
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
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                values = getReducedTaxRatesForBrand().map { it.toSheetKey() },
                decorator = { this.reducedTaxRate = getReducedTaxRatesForBrand().getFromSheetKey(it) },
                writeFunction = { it.reducedTaxRate?.toSheetKey() },
                stringTranslator = stringTranslator,
            )

            CASE_QUANTITY -> EditableIntegerColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.case_quantity_header"),
                identifier = CASE_QUANTITY,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = REQUIRED_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = REQUIRED_HEADER_TEXT_COLOR,
                decorator = { this.caseQuantity = it },
                writeFunction = { it.caseQuantity },
                stringTranslator = stringTranslator,
            )

            OPTION_1_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.option_type"),
                identifier = OPTION_1_NAME,
                width = WIDE_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = ENTRY_NAME_MAX_LENGTH,
                suggestedValues = getLocalizedOptionNames(),
                decorator = { this.option1Name = it },
                writeFunction = { it.option1Name },
                stringTranslator = stringTranslator,
            )

            OPTION_1_VALUE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.option"),
                identifier = OPTION_1_VALUE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = VALUE_MAX_LENGTH,
                decorator = { this.option1Value = it },
                writeFunction = { it.option1Value },
                stringTranslator = stringTranslator,
            )

            OPTION_2_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.option_type_2_3", "2"),
                identifier = OPTION_2_NAME,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = ENTRY_NAME_MAX_LENGTH,
                suggestedValues = getLocalizedOptionNames(),
                decorator = { this.option2Name = it },
                writeFunction = { it.option2Name },
                stringTranslator = stringTranslator,
            )

            OPTION_2_VALUE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.option_2_3", "2"),
                identifier = OPTION_2_VALUE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = VALUE_MAX_LENGTH,
                decorator = { this.option2Value = it },
                writeFunction = { it.option2Value },
                stringTranslator = stringTranslator,
            )

            OPTION_3_NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.option_type_2_3", "3"),
                identifier = OPTION_3_NAME,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = ENTRY_NAME_MAX_LENGTH,
                suggestedValues = getLocalizedOptionNames(),
                decorator = { this.option3Name = it },
                writeFunction = { it.option3Name },
                stringTranslator = stringTranslator,
            )

            OPTION_3_VALUE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.option_2_3", "3"),
                identifier = OPTION_3_VALUE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = VALUE_MAX_LENGTH,
                decorator = { this.option3Value = it },
                writeFunction = { it.option3Value },
                stringTranslator = stringTranslator,
            )

            SKU -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.sku_header"),
                identifier = SKU,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                maxValueLength = BRAND_CODE_MAX_LENGTH,
                decorator = { this.sku = it },
                writeFunction = { it.sku },
                stringTranslator = stringTranslator,
            )

            GTIN -> EditableGtinColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.gtin_header"),
                identifier = GTIN,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                decorator = { this.gtinCode = it },
                writeFunction = { it.gtinCode },
                stringTranslator = stringTranslator,
            )

            FULFILLMENT_BARCODE -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.fulfillment_barcode_header"),
                identifier = FULFILLMENT_BARCODE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                decorator = { this.fulfillmentBarcode = it },
                writeFunction = { it.fulfillmentBarcode },
                stringTranslator = stringTranslator,
            )

            // Override the valid options to constrain
            STATUS_V2 -> {
                val lifecycleStateStrings = productOrOptionStatusTranslationProvider.get()
                EditableConstrainedStringValueColumn(
                    columnIndex = columnIndex,
                    displayName = stringTranslator.get("xlsx_bulk_uploader.product_status_header"),
                    identifier = STATUS_V2,
                    width = SMALL_COLUMN_WIDTH,
                    overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                    overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                    values = getLocalizedProductStatusValues(),
                    writeFunction = { productOrOptionData ->
                        productOrOptionData.status?.let { productOrOptionStatusesConverter.toLifecycleStateString(it) }
                    },
                    decorator = { parsedStatus ->
                        val parsed = productOrOptionStatusesConverter.fromLifecycleStateString(parsedStatus)
                        status = parsed
                        sheetStatus = parsed
                    },
                    stringTranslator = stringTranslator,
                    legacyValuesMapping = mapOf(
                        "Inedito" to lifecycleStateStrings.unpublishedStatusString,
                        "ordinato su prenotazione" to lifecycleStateStrings.backorderedStatusString,
                        "Rupture de stock" to lifecycleStateStrings.outOfStockStatusString,
                    ),
                    isHidden = true,
                )
            }

            // Override super, change color to match its new location
            MADE_IN_COUNTRY -> EditableConstrainedStringValueColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.made_in_country_header"),
                identifier = MADE_IN_COUNTRY,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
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

            USD_TESTER_PRICE, CAD_TESTER_PRICE, GBP_TESTER_PRICE, EUR_TESTER_PRICE, AUD_TESTER_PRICE, MXN_TESTER_PRICE,
            -> getTesterPriceColumnDefinition(
                columnIdentifier = identifier,
                columnIndex = columnIndex,
                brandCurrency = brandCurrency,
            )

            FABRIC_CONTENT -> EditableFabricContentColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.fabric_content_header"),
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                stringTranslator = stringTranslator,
            )

            PREORDERABLE -> EditablePreorderableColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.preorder_header"),
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                trueValueString = bulkUploaderLocalizedStrings.getTrue(),
                falseValueString = bulkUploaderLocalizedStrings.getFalse(),
                stringTranslator = stringTranslator,
            )

            SHIP_BY_START_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.ship_by_date"),
                identifier = SHIP_BY_START_DATE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                decorator = { this.shipByStartDate = it?.setTimeForPreorderDates() },
                writeFunction = { it.shipByStartDate },
                stringTranslator = stringTranslator,
            )

            SHIP_BY_END_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.ship_by_end_date"),
                identifier = SHIP_BY_END_DATE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                decorator = { this.shipByEndDate = it?.setTimeForPreorderDates() },
                writeFunction = { it.shipByEndDate },
                stringTranslator = stringTranslator,
            )

            ORDER_BY_DATE -> EditableDateColumn(
                columnIndex = columnIndex,
                displayName = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.display_name.deadline_to_order"),
                identifier = ORDER_BY_DATE,
                width = SMALL_COLUMN_WIDTH,
                overrideHeaderColor = OPTIONAL_HEADER_COLOR,
                overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
                decorator = { this.orderByDate = it?.setTimeForPreorderDates() },
                writeFunction = { it.orderByDate },
                stringTranslator = stringTranslator,
            )

            else -> super.getColumnDefinitionForColumnIdentifier(identifier, columnIndex, exportColumnFilters)
        }
    }

    override fun maybeGetColumnDefinitionSheetValues(
        identifier: ColumnIdentifier,
        brandToken: Token<BRAND>,
    ): ColumnDefinitionSheetValues? {
        // First attempt to fetch multibound map of column definition builders
        val mappedSheetValues = maybeGetColumnDefinitionSheetValuesFromMap(brandToken, identifier)
        if (mappedSheetValues != null) return mappedSheetValues

        return when (identifier) {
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
                ).withExamplePrefix(stringTranslator),
            )

            USD_PRICE_WHOLESALE,
            CAD_PRICE_WHOLESALE,
            GBP_PRICE_WHOLESALE,
            EUR_PRICE_WHOLESALE,
            AUD_PRICE_WHOLESALE,
            MXN_PRICE_WHOLESALE,
            USD_PRICE_RETAIL,
            CAD_PRICE_RETAIL,
            GBP_PRICE_RETAIL,
            EUR_PRICE_RETAIL,
            AUD_PRICE_RETAIL,
            MXN_PRICE_RETAIL,
            -> getCurrencyColumnDefinitionValues(identifier, brandToken)

            CASE_QUANTITY -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.case_quantity"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_number_valid_text"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.required"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = "1".withExamplePrefix(stringTranslator),
            )

            OPTION_1_NAME -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.option_type_1"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_1_name_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_type_1")
                    .withExamplePrefix(stringTranslator),
            )

            OPTION_1_VALUE -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.options_1"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_1_value_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.requirement.required_if_entered",
                    stringTranslator.get("xlsx_bulk_uploader.option_1_name_header"),
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_1")
                    .withExamplePrefix(stringTranslator),
            )

            OPTION_2_NAME -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.option_type_2_3"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_2_name_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_type_2")
                    .withExamplePrefix(stringTranslator),
            )

            OPTION_2_VALUE -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.options_2_3"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_value_valid"),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.requirement.required_if_entered",
                    stringTranslator.get("xlsx_bulk_uploader.option_2_name_header"),
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_2")
                    .withExamplePrefix(stringTranslator),
            )

            OPTION_3_NAME -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.option_type_2_3"),
                validValuesText = stringTranslator.get(
                    "xlsx_bulk_uploader.option_3_name_valid_values",
                    bulkUploaderLocalizedStrings.getSize(),
                    bulkUploaderLocalizedStrings.getPrepack(),
                    bulkUploaderLocalizedStrings.getMultipleSize(),
                ),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_type_3")
                    .withExamplePrefix(stringTranslator),
            )

            OPTION_3_VALUE -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.options_2_3"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.option_3_value_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.requirement.required_if_entered",
                    stringTranslator.get("xlsx_bulk_uploader.option_3_name_header"),
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.option_3")
                    .withExamplePrefix(stringTranslator),
            )

            SKU -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.sku"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_value_valid"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                exampleText = "10293832".withExamplePrefix(stringTranslator),
            )

            GTIN -> {
                ColumnDefinitionSheetValues(
                    descriptionText = stringTranslator.get("xlsx_bulk_uploader.gtin_description"),
                    validValuesText = stringTranslator.get("xlsx_bulk_uploader.gtin_valid_values"),
                    mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                    canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
                )
            }

            // override the super, change description and valid values
            STATUS_V2 -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = getLocalizedProductStatusValues().joinToString(),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.optional_published_default_subheader",
                    productOrOptionStatusTranslationProvider.get().publishedStatusString,
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = productOrOptionStatusTranslationProvider.get().publishedStatusString
                    .withExamplePrefix(stringTranslator),
            )

            MADE_IN_COUNTRY -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.made_in_country"),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.getCountryName(Country.USA).withExamplePrefix(stringTranslator),
            )

            USD_TESTER_PRICE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.tester_price_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExamplePrice(identifier).withExamplePrefix(stringTranslator),
            )

            CAD_TESTER_PRICE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.tester_price_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExamplePrice(identifier).withExamplePrefix(stringTranslator),
            )

            GBP_TESTER_PRICE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.tester_price_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExamplePrice(identifier).withExamplePrefix(stringTranslator),
            )

            EUR_TESTER_PRICE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.tester_price_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExamplePrice(identifier).withExamplePrefix(stringTranslator),
            )

            AUD_TESTER_PRICE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.tester_price_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExamplePrice(identifier).withExamplePrefix(stringTranslator),
            )

            MXN_TESTER_PRICE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.tester_price_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExamplePrice(identifier).withExamplePrefix(stringTranslator),
            )

            FABRIC_CONTENT -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.fabric_content"),
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.fabric_content_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.fabric_content")
                    .withExamplePrefix(stringTranslator),
            )

            PREORDERABLE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getTrue() + " / " +
                    bulkUploaderLocalizedStrings.getFalse(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.editable_boolean_column.true_value")
                    .withExamplePrefix(stringTranslator),
            )

            SHIP_BY_START_DATE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.ship_by_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.vbs_v2.headers.requirement.required_if_preorder_apparel",
                ),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExampleDateRelativeToNow(7).withExamplePrefix(stringTranslator),
            )

            SHIP_BY_END_DATE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.ship_by_end_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_preorder_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExampleDateRelativeToNow(14).withExamplePrefix(stringTranslator),
            )

            ORDER_BY_DATE -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = stringTranslator.get("xlsx_bulk_uploader.order_by_valid_values"),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_preorder_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = getExampleDateRelativeToNow(5).withExamplePrefix(stringTranslator),
            )

            REDUCED_TAX_RATE -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get(
                    "xlsx_bulk_uploader.reduced_vat_description",
                    getDefaultTaxRatePercent(),
                ),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            )

            else -> super.maybeGetColumnDefinitionSheetValues(identifier, brandToken)
        }
    }

    private fun getCurrencyColumnDefinitionValues(
        columnIdentifier: ColumnIdentifier,
        brandToken: Token<BRAND>,
    ): ColumnDefinitionSheetValues {
        var brandCurrency = bulkProductBrandCurrencyCalculator.get(useCountryCurrency = true)

        brandCurrency = if (brandCurrency !in ALLOWED_CURRENCY) {
            logger.error("$brandCurrency is not supported, falling back to CurrencyUnit.USD")
            CurrencyUnit.USD
        } else {
            brandCurrency
        }

        val columnCurrency = when (columnIdentifier) {
            USD_PRICE_WHOLESALE, USD_PRICE_RETAIL -> CurrencyUnit.USD
            CAD_PRICE_WHOLESALE, CAD_PRICE_RETAIL -> CurrencyUnit.CAD
            GBP_PRICE_WHOLESALE, GBP_PRICE_RETAIL -> CurrencyUnit.GBP
            EUR_PRICE_WHOLESALE, EUR_PRICE_RETAIL -> CurrencyUnit.EUR
            AUD_PRICE_WHOLESALE, AUD_PRICE_RETAIL -> CurrencyUnit.AUD
            MXN_PRICE_WHOLESALE, MXN_PRICE_RETAIL -> MXN
            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
        }
        val descriptionText = when (columnIdentifier) {
            USD_PRICE_WHOLESALE,
            CAD_PRICE_WHOLESALE,
            GBP_PRICE_WHOLESALE,
            EUR_PRICE_WHOLESALE,
            AUD_PRICE_WHOLESALE,
            MXN_PRICE_WHOLESALE,
            -> stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.wholesale_price")
            USD_PRICE_RETAIL,
            CAD_PRICE_RETAIL,
            GBP_PRICE_RETAIL,
            EUR_PRICE_RETAIL,
            AUD_PRICE_RETAIL,
            MXN_PRICE_RETAIL,
            -> stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.retail_price")
            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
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
            stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.required")
        } else {
            stringTranslator.get("xlsx_bulk_uploader.optional_subheader")
        }

        val exampleText = getExamplePrice(columnIdentifier).withExamplePrefix(stringTranslator)

        return ColumnDefinitionSheetValues(
            descriptionText = descriptionText,
            validValuesText = validValuesText,
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
            exampleText = exampleText,
        )
    }

    private fun getTesterPriceColumnDefinition(
        columnIndex: Int,
        columnIdentifier: ColumnIdentifier,
        brandCurrency: CurrencyUnit,
    ): ColumnDefinition<ProductOrOptionData> {
        data class ColumnParams(
            val decorator: ProductOrOptionData.(FaireMoney?) -> Unit,
            val writeFunction: (ProductOrOptionData) -> FaireMoney?,
            val currency: CurrencyUnit,
        )

        val params = when (columnIdentifier) {
            USD_TESTER_PRICE -> ColumnParams(
                decorator = { this.testerPrice = it },
                writeFunction = { it.testerPrice },
                currency = CurrencyUnit.USD,
            )
            CAD_TESTER_PRICE -> ColumnParams(
                decorator = { this.canadianTesterPrice = it },
                writeFunction = { it.canadianTesterPrice },
                currency = CurrencyUnit.CAD,
            )
            GBP_TESTER_PRICE -> ColumnParams(
                decorator = { this.euTesterPrice = it },
                writeFunction = { it.euTesterPrice },
                currency = CurrencyUnit.GBP,
            )
            EUR_TESTER_PRICE -> ColumnParams(
                decorator = { this.euTesterPrice = it },
                writeFunction = { it.euTesterPrice },
                currency = CurrencyUnit.EUR,
            )
            AUD_TESTER_PRICE -> ColumnParams(
                decorator = { this.australianTesterPrice = it },
                writeFunction = { it.australianTesterPrice },
                currency = CurrencyUnit.AUD,
            )
            MXN_TESTER_PRICE -> ColumnParams(
                decorator = { this.mexicanTesterPrice = it },
                writeFunction = { it.mexicanTesterPrice },
                currency = MXN,
            )
            else -> throw IllegalStateException("ColumnIdentifier is not a tester price column")
        }

        return EditablePriceColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get(
                "xlsx_bulk_uploader.vbs_v2.headers.display_name.tester_price",
                brandCurrency.code,
            ),
            identifier = columnIdentifier,
            width = SMALL_COLUMN_WIDTH,
            isHidden = shouldHidePriceColumn(columnIdentifier, brandCurrency),
            overrideHeaderColor = OPTIONAL_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
            currencyUnit = params.currency,
            decorator = params.decorator,
            writeFunction = params.writeFunction,
            stringTranslator = stringTranslator,
        )
    }

    private fun getLocalizedProductStatusValues(): List<String> {
        val productOrOptionStatuses = productOrOptionStatusTranslationProvider.get()

        return listOf(
            productOrOptionStatuses.publishedStatusString,
            productOrOptionStatuses.draftStatusString,
        )
    }

    private fun getExamplePrice(columnIdentifier: ColumnIdentifier): String {
        val examplePriceCents = when (columnIdentifier) {
            USD_PRICE_WHOLESALE,
            CAD_PRICE_WHOLESALE,
            GBP_PRICE_WHOLESALE,
            EUR_PRICE_WHOLESALE,
            AUD_PRICE_WHOLESALE,
            MXN_PRICE_WHOLESALE,
            -> 75_00L
            USD_PRICE_RETAIL,
            CAD_PRICE_RETAIL,
            GBP_PRICE_RETAIL,
            EUR_PRICE_RETAIL,
            AUD_PRICE_RETAIL,
            MXN_PRICE_RETAIL,
            -> 150_00L
            USD_TESTER_PRICE,
            CAD_TESTER_PRICE,
            GBP_TESTER_PRICE,
            EUR_TESTER_PRICE,
            AUD_TESTER_PRICE,
            MXN_TESTER_PRICE,
            -> 10_00L
            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
        }
        val examplePriceCurrency = when (columnIdentifier) {
            USD_PRICE_WHOLESALE, USD_PRICE_RETAIL, USD_TESTER_PRICE -> CurrencyUnit.USD
            CAD_PRICE_WHOLESALE, CAD_PRICE_RETAIL, CAD_TESTER_PRICE -> CurrencyUnit.CAD
            GBP_PRICE_WHOLESALE, GBP_PRICE_RETAIL, GBP_TESTER_PRICE -> CurrencyUnit.GBP
            EUR_PRICE_WHOLESALE, EUR_PRICE_RETAIL, EUR_TESTER_PRICE -> CurrencyUnit.EUR
            AUD_PRICE_WHOLESALE, AUD_PRICE_RETAIL, AUD_TESTER_PRICE -> CurrencyUnit.AUD
            MXN_PRICE_WHOLESALE, MXN_PRICE_RETAIL, MXN_TESTER_PRICE -> MXN
            else -> throw AssertionError("Cannot get currency column definition sheet values for $columnIdentifier")
        }

        val examplePrice = FaireMoney(amountCents = examplePriceCents, currency = examplePriceCurrency.code)
        return moneyFormatter.format(examplePrice)
    }

    private fun getExampleDateRelativeToNow(offsetInDays: Int): String {
        val dateTime = clock.currentDateTime().plusDays(offsetInDays)

        return "${dateTime.year}" +
            "-${dateTime.monthOfYear.toString().padStart(2, '0')}" +
            "-${dateTime.dayOfMonth.toString().padStart(2, '0')}"
    }

    private fun getColorForCurrencyAndColumn(
        brandCurrency: CurrencyUnit,
        columnCurrencyUnit: CurrencyUnit,
    ): ColumnHeaderColor {
        return if (brandCurrency == columnCurrencyUnit) REQUIRED_HEADER_COLOR else OPTIONAL_HEADER_COLOR
    }

    private fun getTextColorForCurrencyAndColumn(
        brandCurrency: CurrencyUnit,
        columnCurrencyUnit: CurrencyUnit,
    ): XlsxColorType {
        return if (brandCurrency == columnCurrencyUnit) REQUIRED_HEADER_TEXT_COLOR else OPTIONAL_HEADER_TEXT_COLOR
    }

    companion object {
        val ALLOWED_CURRENCY = priceCurrencyColumns.map { it.currencyUnit }
    }
}

private fun String.withExamplePrefix(stringTranslator: StringTranslator): String {
    return "${stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.prefix_singular")} $this"
}

private fun ReducedTaxRate.toSheetKey(): String {
    val decimalFormat = DecimalFormat("#.#")
    return "${decimalFormat.format(rate * 100)}%"
}

private fun List<ReducedTaxRate>.getFromSheetKey(key: String): ReducedTaxRate? {
    val rate = key.trimEnd('%').toDoubleOrNull() ?: return null
    val keyRate = rate / 100.0
    return this.firstOrNull { abs(it.rate - keyRate) < TAX_RATE_EPSILON }
}

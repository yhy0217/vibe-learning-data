package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.mapper.config.service.EtsyMapperSheetSelector
import com.faire.catalogs.bulk_products.mapper.config.service.EtsyMapperSheetSelector.Companion.ORIGINAL_ROW_ID_COLUMN
import com.faire.catalogs.bulk_products.mapper.config.service.LinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants.MXN
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.mapper.common.MapperLocalizationContext
import com.faire.mapper.common.MapperOperationConfig
import com.faire.mapper.common.MapperOperationContext
import com.faire.mapper.config.MapperColumnConfig
import com.faire.mapper.config.MapperColumnType.DECIMAL
import com.faire.mapper.config.MapperColumnType.INTEGER
import com.faire.mapper.config.MapperColumnType.STRING
import com.faire.mapper.config.MapperConfig
import com.faire.mapper.config.MapperSheetConfig
import com.faire.mapper.config.MapperSheetSelector
import com.faire.mapper.input.MapperInputParserType
import com.faire.mapper.iterator.EtsyMapperSheetIterator.Companion.VARIANT_VALUES_1_COLUMN
import com.faire.mapper.iterator.EtsyMapperSheetIterator.Companion.VARIANT_VALUES_2_COLUMN
import com.faire.mapper.iterator.MapperSheetIteratorType
import com.faire.mapper.transformation.CapitalizeMapperTransformation
import com.faire.mapper.transformation.CopyMapperTransformation
import com.faire.mapper.transformation.DefaultMapperTransformation
import com.faire.mapper.transformation.MapperTransformationType
import com.faire.mapper.transformation.MapperTransformationType.CAPITALIZE
import com.faire.mapper.transformation.MapperTransformationType.COPY
import com.faire.mapper.transformation.MapperTransformationType.DEFAULT
import com.faire.mapper.transformation.MapperTransformationType.PRICE_CURRENCY_CONVERSION
import com.faire.mapper.transformation.MapperTransformationType.PRODUCT_DESCRIPTION_FORMATTER
import com.faire.mapper.transformation.MapperTransformationType.PRODUCT_NAME_SHORTENER
import com.faire.mapper.transformation.MapperTransformationType.SANITIZE
import com.faire.mapper.transformation.MapperTransformationType.WHOLESALE_PRICE
import com.faire.mapper.transformation.PriceCurrencyConversionMapperTransformation
import com.faire.mapper.transformation.ProductDescriptionFormatterMapperTransformation
import com.faire.mapper.transformation.ProductNameShortenerMapperTransformation
import com.faire.mapper.transformation.RemoveTemporaryColumnsMapperTransformation
import com.faire.mapper.transformation.SanitizeMapperTransformation
import com.faire.mapper.transformation.UniqueColumnValueEnforcerMapperTransformation
import com.faire.mapper.transformation.WholesalePriceMapperTransformation
import com.faire.mapper.validation.ColumnPresentMapperValidation
import com.faire.mapper.validation.MapperValidationType.COLUMN_PRESENT
import com.faire.mapper.validation.MapperValidationType.VALUE_TYPE_PRESENT
import com.faire.mapper.validation.ValueTypePresentMapperValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.AUD
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD

private val IMAGE_COLUMNS = listOf(
    "IMAGE1",
    "IMAGE2",
    "IMAGE3",
    "IMAGE4",
    "IMAGE5",
    "IMAGE6",
    "IMAGE7",
    "IMAGE8",
    "IMAGE9",
    "IMAGE10",
)

private val SOURCE_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "",
    selector = EtsyMapperSheetSelector(),
    columns = listOf(
        MapperColumnConfig(
            name = "TITLE",
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "TITLE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "DESCRIPTION",
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "DESCRIPTION",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "PRICE",
            type = DECIMAL,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "PRICE",
                    ),
                ),
                MapperOperationConfig.of(
                    type = VALUE_TYPE_PRESENT,
                    parameters = ValueTypePresentMapperValidation.Parameters(
                        columnId = "PRICE",
                        expectedColumnType = DECIMAL,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "CURRENCY_CODE",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "QUANTITY",
            type = INTEGER,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "QUANTITY",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "TAGS",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "MATERIALS",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE1",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE2",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE3",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE4",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE5",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE6",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE7",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE8",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE9",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "IMAGE10",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "VARIATION 1 TYPE",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "VARIATION 1 NAME",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "VARIATION 1 VALUES",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "VARIATION 2 TYPE",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "VARIATION 2 NAME",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "VARIATION 2 VALUES",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "SKU",
            type = STRING,
        ),
        MapperColumnConfig(
            name = ORIGINAL_ROW_ID_COLUMN,
            type = STRING,
        ),
    ),
)

private val TARGET_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "Product",
    selector = MapperSheetSelector(),
    iterator = MapperSheetIteratorType.ETSY,
    columns = listOf(
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value,
            nameProvider = { context ->
                LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(context.locale)?.value
            },
            type = STRING,
            referenceNames = listOf("TITLE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRODUCT_NAME_SHORTENER,
                    parameters = ProductNameShortenerMapperTransformation.Parameters(
                        referenceColumn = "TITLE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.STATUS_V2.value,
            type = STRING,
            transformations = listOf(
                MapperOperationConfig.of(
                    type = DEFAULT,
                    parameters = DefaultMapperTransformation.Parameters(
                        defaultValue = "xlsx_bulk_uploader.product_or_option_status.published",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH.value,
            nameProvider = { context ->
                LocaleKeyToColumnIdentifierMapper
                    .mapFromLocaleKeyToProductDescriptionColumnIdentifier(context.locale)?.value
            },
            type = STRING,
            referenceNames = listOf("DESCRIPTION"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = "DESCRIPTION",
                    ),
                ),
                MapperOperationConfig.of(
                    type = PRODUCT_DESCRIPTION_FORMATTER,
                    parameters = ProductDescriptionFormatterMapperTransformation.Parameters(
                        referenceColumn = "DESCRIPTION",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SELLING_METHOD.value,
            type = STRING,
            transformations = listOf(
                MapperOperationConfig.of(
                    type = DEFAULT,
                    parameters = DefaultMapperTransformation.Parameters(
                        defaultValue = "xlsx_bulk_uploader.by_the_item_selling_method",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY.value,
            type = STRING,
            transformations = listOf(
                MapperOperationConfig.of(
                    type = DEFAULT,
                    parameters = DefaultMapperTransformation.Parameters(
                        defaultValue = "1",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SKU.value,
            type = STRING,
            referenceNames = listOf("SKU"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("SKU"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_NAME.value,
            type = STRING,
            referenceNames = listOf("VARIATION 1 NAME"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = CAPITALIZE,
                    parameters = CapitalizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 1 NAME",
                    ),
                ),
                MapperOperationConfig.of(
                    type = SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 1 NAME",
                    ),
                ),
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        suffix = "|Multiple",
                        referenceColumns = listOf("VARIATION 1 NAME"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_VALUE.value,
            type = STRING,
            referenceNames = listOf("VARIATION 1 VALUES"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = CAPITALIZE,
                    parameters = CapitalizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 1 VALUES",
                        delimiter = ',',
                    ),
                ),
                MapperOperationConfig.of(
                    type = SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 1 VALUES",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_NAME.value,
            type = STRING,
            referenceNames = listOf("VARIATION 2 NAME"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = CAPITALIZE,
                    parameters = CapitalizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 2 NAME",
                    ),
                ),
                MapperOperationConfig.of(
                    type = SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 2 NAME",
                    ),
                ),
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        suffix = "|Multiple",
                        referenceColumns = listOf("VARIATION 2 NAME"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_VALUE.value,
            type = STRING,
            referenceNames = listOf("VARIATION 2 VALUES"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = CAPITALIZE,
                    parameters = CapitalizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 2 VALUES",
                        delimiter = ',',
                    ),
                ),
                MapperOperationConfig.of(
                    type = SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = "VARIATION 2 VALUES",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_NAME.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_VALUE.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = USD,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = USD,
                    ),
                ),
                MapperOperationConfig.of(
                    type = WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "PRICE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = CAD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CAD, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = CAD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CAD, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "PRICE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = EUR,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, EUR, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = EUR,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, EUR, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "PRICE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = GBP,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, GBP, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = GBP,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, GBP, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "PRICE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = AUD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, AUD, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = AUD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, AUD, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "PRICE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MXN_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = MXN,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, MXN, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MXN_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("PRICE", "CURRENCY_CODE"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "PRICE",
                        currencyColumn = "CURRENCY_CODE",
                        targetCurrency = MXN,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, MXN, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "PRICE",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_IMAGES.value,
            type = STRING,
            referenceNames = IMAGE_COLUMNS,
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = IMAGE_COLUMNS,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            type = STRING,
            referenceNames = listOf("QUANTITY"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("QUANTITY"),
                        condition = ::copyHandInventoryCondition,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ORIGINAL_ROW_ID_COLUMN,
            type = STRING,
            referenceNames = listOf(ORIGINAL_ROW_ID_COLUMN),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf(ORIGINAL_ROW_ID_COLUMN),
                    ),
                ),
            ),
        ),
    ),
)

/**
 * Only copy the on-hand inventory if the variant values columns are not present.
 */
internal fun copyHandInventoryCondition(context: MapperOperationContext): Boolean {
    val headerRow = context.header ?: return true
    val variantValues1ColumnIndex = headerRow.cells.firstOrNull { it.value == VARIANT_VALUES_1_COLUMN }?.columnIndex
    val variantValues2ColumnIndex = headerRow.cells.firstOrNull { it.value == VARIANT_VALUES_2_COLUMN }?.columnIndex

    val variantValues1 = context.row?.cells?.firstOrNull { it.columnIndex == variantValues1ColumnIndex }?.value
    val variantValues2 = context.row?.cells?.firstOrNull { it.columnIndex == variantValues2ColumnIndex }?.value

    return (variantValues1ColumnIndex == null || variantValues1.isNullOrEmpty())
        && (variantValues2ColumnIndex == null || variantValues2.isNullOrEmpty())
}

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EtsyLinesheetMapperConfigProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
) : LinesheetMapperConfigProvider {
    override fun get(locale: LocaleKey, currency: CurrencyUnit): MapperConfig {
        val localizationContext = MapperLocalizationContext(
            locale = locale,
            stringTranslator = stringTranslator,
            currency = currency,
        )

        val nameLocalized = LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(locale)?.value
            ?: ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value

        return MapperConfig(
            name = "Etsy",
            validations = listOf(),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = MapperTransformationType.UNIQUE_COLUMN_VALUE_ENFORCER,
                    parameters = UniqueColumnValueEnforcerMapperTransformation.Parameters(
                        primaryReferenceColumn = nameLocalized,
                        secondaryReferenceColumn = ORIGINAL_ROW_ID_COLUMN,
                        ignoreConsecutiveRows = true,
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.REMOVE_TEMPORARY_COLUMNS,
                    parameters = RemoveTemporaryColumnsMapperTransformation.Parameters(
                        temporaryColumns = listOf(ORIGINAL_ROW_ID_COLUMN),
                    ),
                ),
            ),
            source = SOURCE_SHEET_CONFIG,
            target = TARGET_SHEET_CONFIG.copy(
                localizedSheetName = { _ -> bulkUploaderLocalizedStrings.getProducts(locale) },
            ),

            supportedInputTypes = listOf(MapperInputParserType.XLSX, MapperInputParserType.CSV),
        ).getLocalized(localizationContext)
    }
}

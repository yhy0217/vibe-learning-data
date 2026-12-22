package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.mapper.config.service.LinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.mapper.common.MapperLocalizationContext
import com.faire.mapper.common.MapperOperationConfig
import com.faire.mapper.config.MapperColumnConfig
import com.faire.mapper.config.MapperColumnType.STRING
import com.faire.mapper.config.MapperConfig
import com.faire.mapper.config.MapperSheetConfig
import com.faire.mapper.config.MapperSheetSelector
import com.faire.mapper.input.MapperInputParserType
import com.faire.mapper.iterator.MapperSheetIteratorType
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.DESCRIPTION_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.HANDLE_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.IMAGE_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.OPTION_1_NAME_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.OPTION_1_VALUE_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.OPTION_2_NAME_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.OPTION_3_NAME_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.PUBLISHED_COLUMN_NAME
import com.faire.mapper.iterator.ShopifyMapperSheetIterator.Companion.TITLE_COLUMN_NAME
import com.faire.mapper.transformation.CopyFirstMatchMapperTransformation
import com.faire.mapper.transformation.CopyMapperTransformation
import com.faire.mapper.transformation.DefaultMapperTransformation
import com.faire.mapper.transformation.MapperTransformationType
import com.faire.mapper.transformation.MapperTransformationType.COPY
import com.faire.mapper.transformation.MapperTransformationType.COPY_FIRST_MATCH
import com.faire.mapper.transformation.MapperTransformationType.DEFAULT
import com.faire.mapper.transformation.MapperTransformationType.PRICE_CURRENCY_CONVERSION
import com.faire.mapper.transformation.MapperTransformationType.PRODUCT_DESCRIPTION_FORMATTER
import com.faire.mapper.transformation.MapperTransformationType.PRODUCT_NAME_SHORTENER
import com.faire.mapper.transformation.MapperTransformationType.SANITIZE
import com.faire.mapper.transformation.MapperTransformationType.STRING_TO_STRING
import com.faire.mapper.transformation.PriceCurrencyConversionMapperTransformation
import com.faire.mapper.transformation.ProductDescriptionFormatterMapperTransformation
import com.faire.mapper.transformation.ProductNameShortenerMapperTransformation
import com.faire.mapper.transformation.RemoveTemporaryColumnsMapperTransformation
import com.faire.mapper.transformation.SanitizeMapperTransformation
import com.faire.mapper.transformation.StringToStringMapperTransformation
import com.faire.mapper.transformation.UniqueColumnValueEnforcerMapperTransformation
import com.faire.mapper.transformation.WholesalePriceMapperTransformation
import com.faire.mapper.validation.ColumnPresentMapperValidation
import com.faire.mapper.validation.MapperValidationType
import com.faire.product.GlobalTradeItemNumber
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val SHOPIFY_DEFAULT_OPTION_1_NAME = "Title"
private const val SHOPIFY_DEFAULT_OPTION_1_VALUE = "Default Title"
private const val TEMPORARY_HANDLE_COLUMN_NAME = "_Handle"

private val SOURCE_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "",
    selector = MapperSheetSelector(),
    columns = listOf(
        MapperColumnConfig(
            name = HANDLE_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = HANDLE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = TITLE_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = TITLE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = DESCRIPTION_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = DESCRIPTION_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = PUBLISHED_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = PUBLISHED_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = OPTION_1_NAME_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = OPTION_1_NAME_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = OPTION_1_VALUE_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = OPTION_1_VALUE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "Option2 Name",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Option2 Value",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Option3 Name",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Option3 Value",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Variant SKU",
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "Variant SKU",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "Variant Grams",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Variant Weight Unit",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Variant Inventory Qty",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Variant Price",
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "Variant Barcode",
            type = STRING,
        ),
        MapperColumnConfig(
            name = IMAGE_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = IMAGE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = "Variant Image",
            type = STRING,
        ),
    ),
)

private val TARGET_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "Product",
    iterator = MapperSheetIteratorType.SHOPIFY,
    selector = MapperSheetSelector(),
    columns = listOf(
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value,
            nameProvider = { context ->
                LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(context.locale)?.value
            },
            type = STRING,
            referenceNames = listOf("Title"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRODUCT_NAME_SHORTENER,
                    parameters = ProductNameShortenerMapperTransformation.Parameters(
                        referenceColumn = "Title",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.STATUS_V2.value,
            type = STRING,
            referenceNames = listOf("Published"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = STRING_TO_STRING,
                    parameters = StringToStringMapperTransformation.Parameters(
                        referenceColumn = "Published",
                        sourceToTargetMap = mapOf(
                            "TRUE" to "xlsx_bulk_uploader.product_or_option_status.published",
                            "FALSE" to "xlsx_bulk_uploader.product_or_option_status.unpublished",
                        ),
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
            referenceNames = listOf(DESCRIPTION_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = DESCRIPTION_COLUMN_NAME,
                    ),
                ),
                MapperOperationConfig.of(
                    type = PRODUCT_DESCRIPTION_FORMATTER,
                    parameters = ProductDescriptionFormatterMapperTransformation.Parameters(
                        referenceColumn = DESCRIPTION_COLUMN_NAME,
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
            name = ProductColumnIdentifier.CASE_QUANTITY.value,
            type = STRING,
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
            name = ProductColumnIdentifier.ITEM_WEIGHT.value,
            type = STRING,
            referenceNames = listOf("Variant Grams"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Variant Grams"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
            type = STRING,
            referenceNames = listOf(),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = DEFAULT,
                    parameters = DefaultMapperTransformation.Parameters(
                        defaultValue = "g",
                    ),
                ),
            ),

        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_LENGTH.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WIDTH.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_HEIGHT.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_STATUS.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SKU.value,
            type = STRING,
            referenceNames = listOf("Variant SKU"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Variant SKU"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_NAME.value,
            type = STRING,
            referenceNames = listOf(OPTION_1_NAME_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_FIRST_MATCH,
                    parameters = CopyFirstMatchMapperTransformation.Parameters(
                        referenceColumns = listOf(OPTION_1_NAME_COLUMN_NAME),
                        predicate = { it != SHOPIFY_DEFAULT_OPTION_1_NAME },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_VALUE.value,
            type = STRING,
            referenceNames = listOf(OPTION_1_VALUE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_FIRST_MATCH,
                    parameters = CopyFirstMatchMapperTransformation.Parameters(
                        referenceColumns = listOf(OPTION_1_VALUE_COLUMN_NAME),
                        predicate = { it != SHOPIFY_DEFAULT_OPTION_1_VALUE },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_NAME.value,
            type = STRING,
            referenceNames = listOf(OPTION_2_NAME_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf(OPTION_2_NAME_COLUMN_NAME),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_VALUE.value,
            type = STRING,
            referenceNames = listOf("Option2 Value"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Option2 Value"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_NAME.value,
            type = STRING,
            referenceNames = listOf(OPTION_3_NAME_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf(OPTION_3_NAME_COLUMN_NAME),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_VALUE.value,
            type = STRING,
            referenceNames = listOf("Option3 Value"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Option3 Value"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.USD,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.USD,
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.CAD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.CAD, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.CAD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.CAD, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.EUR,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.EUR, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.EUR,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.EUR, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.GBP,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.GBP, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.GBP,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.GBP, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.AUD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.AUD, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.AUD,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnit.AUD, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MXN_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnitConstants.MXN,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnitConstants.MXN, price)
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MXN_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf("Variant Price"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = "Variant Price",
                        currencyColumn = null,
                        targetCurrency = CurrencyUnitConstants.MXN,
                        converterOverride = { currency, price ->
                            keepPriceIfSameCurrency(currency, CurrencyUnitConstants.MXN, price)
                        },
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = "Variant Price",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_IMAGE.value,
            type = STRING,
            referenceNames = listOf("Variant Image", "Image Src"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_FIRST_MATCH,
                    parameters = CopyFirstMatchMapperTransformation.Parameters(
                        referenceColumns = listOf("Variant Image", "Image Src"),
                        predicate = { it.isNotEmpty() && !it.trim().contains(" ") },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_IMAGES.value,
            type = STRING,
            referenceNames = listOf("Image Src"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Image Src"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            type = STRING,
            referenceNames = listOf("Variant Inventory Qty"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Variant Inventory Qty"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GTIN.value,
            type = STRING,
            referenceNames = listOf("Variant Barcode"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_FIRST_MATCH,
                    parameters = CopyFirstMatchMapperTransformation.Parameters(
                        referenceColumns = listOf("Variant Barcode"),
                        predicate = { GlobalTradeItemNumber.create(it) is GlobalTradeItemNumber },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = TEMPORARY_HANDLE_COLUMN_NAME,
            type = STRING,
            referenceNames = listOf("Handle"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Handle"),
                    ),
                ),
            ),
        ),
    ),
)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ShopifyLinesheetMapperConfigProvider @Inject constructor(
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
            name = "Shopify",
            validations = listOf(),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = MapperTransformationType.UNIQUE_COLUMN_VALUE_ENFORCER,
                    parameters = UniqueColumnValueEnforcerMapperTransformation.Parameters(
                        primaryReferenceColumn = nameLocalized,
                        secondaryReferenceColumn = TEMPORARY_HANDLE_COLUMN_NAME,
                        ignoreConsecutiveRows = true,
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.REMOVE_TEMPORARY_COLUMNS,
                    parameters = RemoveTemporaryColumnsMapperTransformation.Parameters(
                        temporaryColumns = listOf(TEMPORARY_HANDLE_COLUMN_NAME),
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

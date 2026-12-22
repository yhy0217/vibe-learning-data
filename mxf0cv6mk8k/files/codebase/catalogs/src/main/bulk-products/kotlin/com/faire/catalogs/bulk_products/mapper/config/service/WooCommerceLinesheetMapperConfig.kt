package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.mapper.config.service.LinesheetMapperConfigProvider
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.PRODUCT_DESCRIPTION_MAX_LENGTH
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
import com.faire.mapper.config.MapperColumnType.DECIMAL
import com.faire.mapper.config.MapperColumnType.INTEGER
import com.faire.mapper.config.MapperColumnType.STRING
import com.faire.mapper.config.MapperConfig
import com.faire.mapper.config.MapperSheetConfig
import com.faire.mapper.config.MapperSheetSelector
import com.faire.mapper.input.MapperInputParserType
import com.faire.mapper.iterator.MapperSheetIteratorType
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.DESCRIPTION_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.ID_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.IMAGES_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.OPTION_IMAGE_PREFIX
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.OPTION_PUBLISHED_PREFIX
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.PARENT_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.PRICE_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.PRODUCT_NAME_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.PUBLISHED_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.SHORT_DESCRIPTION_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.SKU_COLUMN_NAME
import com.faire.mapper.iterator.WooCommerceMapperSheetIterator.Companion.TYPE_COLUMN_NAME
import com.faire.mapper.transformation.CopyFirstMatchMapperTransformation
import com.faire.mapper.transformation.CopyHeaderToCellMapperTransformation
import com.faire.mapper.transformation.CopyMapperTransformation
import com.faire.mapper.transformation.DefaultMapperTransformation
import com.faire.mapper.transformation.ExtractSubstringMapperTransformation
import com.faire.mapper.transformation.FormatListMapperTransformation
import com.faire.mapper.transformation.MapperTransformationType
import com.faire.mapper.transformation.MapperTransformationType.COPY
import com.faire.mapper.transformation.MapperTransformationType.COPY_HEADER
import com.faire.mapper.transformation.MapperTransformationType.DEFAULT
import com.faire.mapper.transformation.MapperTransformationType.EXTRACT_SUBSTRING
import com.faire.mapper.transformation.MapperTransformationType.FORMAT_LIST
import com.faire.mapper.transformation.MapperTransformationType.PRICE_CURRENCY_CONVERSION
import com.faire.mapper.transformation.MapperTransformationType.PRODUCT_NAME_SHORTENER
import com.faire.mapper.transformation.MapperTransformationType.STRING_TO_STRING
import com.faire.mapper.transformation.PriceCurrencyConversionMapperTransformation
import com.faire.mapper.transformation.ProductDescriptionFormatterMapperTransformation
import com.faire.mapper.transformation.ProductNameShortenerMapperTransformation
import com.faire.mapper.transformation.SanitizeMapperTransformation
import com.faire.mapper.transformation.StringToStringMapperTransformation
import com.faire.mapper.transformation.UniqueColumnValueEnforcerMapperTransformation
import com.faire.mapper.transformation.WholesalePriceMapperTransformation
import com.faire.mapper.validation.ColumnPresentMapperValidation
import com.faire.mapper.validation.MapperValidationType
import com.faire.mapper.validation.ValueTypePresentMapperValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val SOURCE_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "",
    selector = MapperSheetSelector(),
    columns = listOf(
        MapperColumnConfig(
            name = ID_COLUMN_NAME,
            type = INTEGER,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "ID",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = TYPE_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "Type",
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperValidationType.VALUE_TYPE_PRESENT,
                    parameters = ValueTypePresentMapperValidation.Parameters(
                        columnId = "Type",
                        expectedColumnType = STRING,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = SKU_COLUMN_NAME,
            type = STRING,
        ),
        MapperColumnConfig(
            name = PRODUCT_NAME_COLUMN_NAME,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = MapperValidationType.COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = "Name",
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
            name = SHORT_DESCRIPTION_COLUMN_NAME,
            type = STRING,
        ),
        MapperColumnConfig(
            name = DESCRIPTION_COLUMN_NAME,
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Stock",
            type = INTEGER,
        ),
        MapperColumnConfig(
            name = "Weight",
            nameRegex = "^Weight\\s*\\(([^)]+)\\)".toRegex(),
            type = DECIMAL,
        ),
        MapperColumnConfig(
            name = "Length",
            nameRegex = "^Length\\s*\\(([^)]+)\\)".toRegex(),
            type = DECIMAL,
        ),
        MapperColumnConfig(
            name = "Width",
            nameRegex = "^Width\\s*\\(([^)]+)\\)".toRegex(),
            type = DECIMAL,
        ),
        MapperColumnConfig(
            name = "Height",
            nameRegex = "^Height\\s*\\(([^)]+)\\)".toRegex(),
            type = DECIMAL,
        ),
        MapperColumnConfig(
            name = PRICE_COLUMN_NAME,
            type = DECIMAL,
        ),
        MapperColumnConfig(
            name = IMAGES_COLUMN_NAME,
            type = STRING,
        ),
        MapperColumnConfig(
            name = PARENT_COLUMN_NAME,
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Attribute 1 name",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Attribute 1 value(s)",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Attribute 2 name",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Attribute 2 value(s)",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Attribute 3 name",
            type = STRING,
        ),
        MapperColumnConfig(
            name = "Attribute 3 value(s)",
            type = STRING,
        ),
    ),
)

private val TARGET_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "Product",
    iterator = MapperSheetIteratorType.WOO_COMMERCE,
    selector = MapperSheetSelector(),
    columns = listOf(
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value,
            nameProvider = { context ->
                LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(context.locale)?.value
            },
            type = STRING,
            referenceNames = listOf("Name"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRODUCT_NAME_SHORTENER,
                    parameters = ProductNameShortenerMapperTransformation.Parameters(
                        referenceColumn = "Name",
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.STATUS_V2.value,
            type = STRING,
            referenceNames = listOf(PUBLISHED_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = EXTRACT_SUBSTRING,
                    parameters = ExtractSubstringMapperTransformation.Parameters(
                        referenceColumn = PUBLISHED_COLUMN_NAME,
                        extract = { it.substringBefore(OPTION_PUBLISHED_PREFIX) },
                    ),
                ),
                MapperOperationConfig.of(
                    type = STRING_TO_STRING,
                    parameters = StringToStringMapperTransformation.Parameters(
                        referenceColumn = PUBLISHED_COLUMN_NAME,
                        sourceToTargetMap = mapOf(
                            "1" to "xlsx_bulk_uploader.product_or_option_status.published",
                            "0" to "xlsx_bulk_uploader.product_or_option_status.unpublished",
                            "-1" to "xlsx_bulk_uploader.product_or_option_status.unpublished",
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
            referenceNames = listOf(DESCRIPTION_COLUMN_NAME, SHORT_DESCRIPTION_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = MapperTransformationType.COPY_FIRST_MATCH,
                    parameters = CopyFirstMatchMapperTransformation.Parameters(
                        referenceColumns = listOf(DESCRIPTION_COLUMN_NAME, SHORT_DESCRIPTION_COLUMN_NAME),
                        predicate = { it.isNotEmpty() && it.length < PRODUCT_DESCRIPTION_MAX_LENGTH },
                        defaultColumn = DESCRIPTION_COLUMN_NAME,
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.SANITIZE,
                    parameters = SanitizeMapperTransformation.Parameters(
                        referenceColumn = DESCRIPTION_COLUMN_NAME,
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.PRODUCT_DESCRIPTION_FORMATTER,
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
            referenceNames = listOf("Weight"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Weight"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
            type = STRING,
            referenceNames = listOf("Weight"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_HEADER,
                    parameters = CopyHeaderToCellMapperTransformation.Parameters(
                        referenceColumn = "Weight",
                        extractor = ::extractDimensionsUnit,
                    ),
                ),
                MapperOperationConfig.of(
                    type = STRING_TO_STRING,
                    parameters = StringToStringMapperTransformation.Parameters(
                        referenceColumn = "Weight",
                        sourceToTargetMap = mapOf(
                            "kgs" to "kg",
                            "gs" to "g",
                            "lbs" to "lb",
                            "ozs" to "oz",
                        ),
                        defaultValue = null,
                        localizeValues = false,
                    ),
                ),
            ),

        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_LENGTH.value,
            type = STRING,
            referenceNames = listOf("Length"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Length"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WIDTH.value,
            type = STRING,
            referenceNames = listOf("Width"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Width"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_HEIGHT.value,
            type = STRING,
            referenceNames = listOf("Height"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Height"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT.value,
            type = STRING,
            referenceNames = listOf("Length"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_HEADER,
                    parameters = CopyHeaderToCellMapperTransformation.Parameters(
                        referenceColumn = "Length",
                        extractor = ::extractDimensionsUnit,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_STATUS.value,
            type = STRING,
            referenceNames = listOf(PUBLISHED_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = EXTRACT_SUBSTRING,
                    parameters = ExtractSubstringMapperTransformation.Parameters(
                        referenceColumn = PUBLISHED_COLUMN_NAME,
                        extract = { it.substringAfter(OPTION_PUBLISHED_PREFIX, "") },
                    ),
                ),
                MapperOperationConfig.of(
                    type = STRING_TO_STRING,
                    parameters = StringToStringMapperTransformation.Parameters(
                        referenceColumn = PUBLISHED_COLUMN_NAME,
                        sourceToTargetMap = mapOf(
                            "1" to "xlsx_bulk_uploader.product_or_option_status.published",
                            "0" to "xlsx_bulk_uploader.product_or_option_status.unpublished",
                            "-1" to "xlsx_bulk_uploader.product_or_option_status.unpublished",
                        ),
                        defaultValue = "",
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
            referenceNames = listOf("Attribute 1 name"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Attribute 1 name"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_VALUE.value,
            type = STRING,
            referenceNames = listOf("Attribute 1 value(s)"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Attribute 1 value(s)"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_NAME.value,
            type = STRING,
            referenceNames = listOf("Attribute 2 name"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Attribute 2 name"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_VALUE.value,
            type = STRING,
            referenceNames = listOf("Attribute 2 value(s)"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Attribute 2 value(s)"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_NAME.value,
            type = STRING,
            referenceNames = listOf("Attribute 3 name"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Attribute 3 name"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_VALUE.value,
            type = STRING,
            referenceNames = listOf("Attribute 3 value(s)"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Attribute 3 value(s)"),
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.USD,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
                        currencyColumn = null,
                        targetCurrency = CurrencyUnit.USD,
                    ),
                ),
                MapperOperationConfig.of(
                    type = MapperTransformationType.WHOLESALE_PRICE,
                    parameters = WholesalePriceMapperTransformation.Parameters(
                        referenceColumn = PRICE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
                        referenceColumn = PRICE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
                        referenceColumn = PRICE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
                        referenceColumn = PRICE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
                        referenceColumn = PRICE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MXN_PRICE_RETAIL.value,
            type = STRING,
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
            referenceNames = listOf(PRICE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = PRICE_CURRENCY_CONVERSION,
                    parameters = PriceCurrencyConversionMapperTransformation.Parameters(
                        priceColumn = PRICE_COLUMN_NAME,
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
                        referenceColumn = PRICE_COLUMN_NAME,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_IMAGE.value,
            type = STRING,
            referenceNames = listOf(IMAGES_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = EXTRACT_SUBSTRING,
                    parameters = ExtractSubstringMapperTransformation.Parameters(
                        referenceColumn = IMAGES_COLUMN_NAME,
                        extract = { it.substringAfter(OPTION_IMAGE_PREFIX, "") },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_IMAGES.value,
            type = STRING,
            referenceNames = listOf(IMAGES_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = EXTRACT_SUBSTRING,
                    parameters = ExtractSubstringMapperTransformation.Parameters(
                        referenceColumn = IMAGES_COLUMN_NAME,
                        extract = { it.substringBefore(OPTION_IMAGE_PREFIX) },
                    ),
                ),
                MapperOperationConfig.of(
                    type = FORMAT_LIST,
                    parameters = FormatListMapperTransformation.Parameters(
                        referenceColumn = IMAGES_COLUMN_NAME,
                        sourceSeparator = ",",
                        targetSeparator = " ",
                        trimWhitespace = true,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            type = STRING,
            referenceNames = listOf("Stock"),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY,
                    parameters = CopyMapperTransformation.Parameters(
                        referenceColumns = listOf("Stock"),
                    ),
                ),
            ),
        ),
    ),
)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class WooCommerceLinesheetMapperConfigProvider @Inject constructor(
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
            name = "WooCommerce",
            validations = listOf(),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = MapperTransformationType.UNIQUE_COLUMN_VALUE_ENFORCER,
                    parameters = UniqueColumnValueEnforcerMapperTransformation.Parameters(
                        primaryReferenceColumn = nameLocalized,
                        ignoreConsecutiveRows = true,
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

private fun extractDimensionsUnit(header: String): String {
    val match = Regex("^.*\\(([^)]+)\\)$").find(header)
    return match?.groupValues?.get(1) ?: ""
}

package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
import com.faire.mapper.transformation.CopyMapperTransformation
import com.faire.mapper.transformation.MapperTransformationType.COPY
import com.faire.mapper.validation.ColumnPresentMapperValidation
import com.faire.mapper.validation.MapperValidationType.COLUMN_PRESENT
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val PRODUCT_IMAGE_NAME_1 = "product_image_name_1"
private const val PRODUCT_IMAGE_NAME_2 = "product_image_name_2"
private const val PRODUCT_IMAGE_NAME_3 = "product_image_name_3"
private const val PRODUCT_IMAGE_NAME_4 = "product_image_name_4"

private const val FAIRE_TEMPLATE_SHEET_INDEX = 1
private const val FAIRE_TEMPLATE_HEADER_ROW_INDEX = 2

private val SOURCE_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "",
    selector = MapperSheetSelector(
        sheetIndex = FAIRE_TEMPLATE_SHEET_INDEX,
        headerRowIndex = FAIRE_TEMPLATE_HEADER_ROW_INDEX,
    ),
    columns = listOf(
        MapperColumnConfig(
            name = PRODUCT_NAME_ENGLISH.value,
            nameProvider = { context ->
                LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductNameColumnIdentifier(context.locale)?.value
            },
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = PRODUCT_NAME_ENGLISH.value,
                        columnIdProvider = { context ->
                            LocaleKeyToColumnIdentifierMapper
                                .mapFromLocaleKeyToProductNameColumnIdentifier(context.locale)?.value
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.STATUS_V2.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.STATUS_V2.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_TOKEN.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.PRODUCT_TOKEN.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PRODUCT_TYPE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.PRODUCT_TYPE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = PRODUCT_DESCRIPTION_ENGLISH.value,
            nameProvider = { context ->
                LocaleKeyToColumnIdentifierMapper.mapFromLocaleKeyToProductDescriptionColumnIdentifier(context.locale)
                    ?.value
            },
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = PRODUCT_DESCRIPTION_ENGLISH.value,
                        columnIdProvider = { context ->
                            LocaleKeyToColumnIdentifierMapper
                                .mapFromLocaleKeyToProductDescriptionColumnIdentifier(context.locale)?.value
                        },
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SELLING_METHOD.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.SELLING_METHOD.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_QUANTITY.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_QUANTITY.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WEIGHT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ITEM_WEIGHT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_LENGTH.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ITEM_LENGTH.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_WIDTH.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ITEM_WIDTH.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_HEIGHT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ITEM_HEIGHT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_WEIGHT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_WEIGHT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_WEIGHT_UNIT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_WEIGHT_UNIT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_LENGTH.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_LENGTH.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_WIDTH.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_WIDTH.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_HEIGHT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_HEIGHT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CASE_DIMENSIONS_UNIT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CASE_DIMENSIONS_UNIT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_STATUS.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_STATUS.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SKU.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.SKU.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GTIN.value,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_NAME.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_1_NAME.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_VALUE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_1_VALUE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_NAME.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_2_NAME.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_2_VALUE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_2_VALUE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_NAME.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_3_NAME.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_3_VALUE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_3_VALUE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_IMAGE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.OPTION_IMAGE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.PREORDERABLE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.PREORDERABLE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SHIP_BY_START_DATE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.SHIP_BY_START_DATE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.SHIP_BY_END_DATE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.SHIP_BY_END_DATE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ORDER_BY_DATE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ORDER_BY_DATE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = PRODUCT_IMAGE_NAME_1,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = PRODUCT_IMAGE_NAME_1,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = PRODUCT_IMAGE_NAME_2,
            type = STRING,
        ),
        MapperColumnConfig(
            name = PRODUCT_IMAGE_NAME_3,
            type = STRING,
        ),
        MapperColumnConfig(
            name = PRODUCT_IMAGE_NAME_4,
            type = STRING,
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.MADE_IN_COUNTRY.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.MADE_IN_COUNTRY.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_TESTER_PRICE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.USD_TESTER_PRICE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_TESTER_PRICE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CAD_TESTER_PRICE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_TESTER_PRICE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.GBP_TESTER_PRICE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_TESTER_PRICE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.EUR_TESTER_PRICE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_TESTER_PRICE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.AUD_TESTER_PRICE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.HAS_CUSTOMIZATION.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.HAS_CUSTOMIZATION.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CUSTOMIZATION_MOQ.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CUSTOMIZATION_MOQ.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.USD_CUSTOMIZATION_CHARGE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.USD_CUSTOMIZATION_CHARGE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CAD_CUSTOMIZATION_CHARGE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CAD_CUSTOMIZATION_CHARGE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.GBP_CUSTOMIZATION_CHARGE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.GBP_CUSTOMIZATION_CHARGE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.EUR_CUSTOMIZATION_CHARGE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.EUR_CUSTOMIZATION_CHARGE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.AUD_CUSTOMIZATION_CHARGE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.AUD_CUSTOMIZATION_CHARGE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.RESTOCK_DATE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.RESTOCK_DATE.value,
                    ),
                ),
            ),
        ),
        MapperColumnConfig(
            name = ProductColumnIdentifier.TARIFF_CODE.value,
            type = STRING,
            validations = listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(
                        columnId = ProductColumnIdentifier.TARIFF_CODE.value,
                    ),
                ),
            ),
        ),
    ),
)

private val TARGET_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "Product",
    iterator = MapperSheetIteratorType.ONE_TO_ONE,
    selector = MapperSheetSelector(),
    columns = SOURCE_SHEET_CONFIG.columns.mapNotNull { column ->
        when (column.name) {
            PRODUCT_NAME_ENGLISH.name -> column.copy(
                validations = listOf(),
                referenceNames = listOf(column.name),
                transformations = listOf(
                    MapperOperationConfig.of(
                        type = COPY,
                        parameters = CopyMapperTransformation.Parameters(
                            referenceColumns = listOf(),
                            referenceColumnRegex = "^product_name_.*".toRegex(),
                        ),
                    ),
                ),
            )
            PRODUCT_DESCRIPTION_ENGLISH.name -> column.copy(
                validations = listOf(),
                referenceNames = listOf(column.name),
                transformations = listOf(
                    MapperOperationConfig.of(
                        type = COPY,
                        parameters = CopyMapperTransformation.Parameters(
                            referenceColumns = listOf(),
                            referenceColumnRegex = "^product_description_.*".toRegex(),
                        ),
                    ),
                ),
            )
            PRODUCT_IMAGE_NAME_1 -> MapperColumnConfig(
                name = ProductColumnIdentifier.PRODUCT_IMAGES.value,
                type = STRING,
                validations = listOf(),
                referenceNames = listOf(
                    PRODUCT_IMAGE_NAME_1,
                    PRODUCT_IMAGE_NAME_2,
                    PRODUCT_IMAGE_NAME_3,
                    PRODUCT_IMAGE_NAME_4,
                ),
                transformations = listOf(
                    MapperOperationConfig.of(
                        type = COPY,
                        parameters = CopyMapperTransformation.Parameters(
                            referenceColumns = listOf(),
                            referenceColumnRegex = "^product_image_name_.*".toRegex(),
                        ),
                    ),
                ),
            )
            PRODUCT_IMAGE_NAME_2, PRODUCT_IMAGE_NAME_3, PRODUCT_IMAGE_NAME_4 -> null
            else ->
                column.copy(
                    validations = listOf(),
                    referenceNames = listOf(column.name),
                    transformations = listOf(
                        MapperOperationConfig.of(
                            type = COPY,
                            parameters = CopyMapperTransformation.Parameters(
                                referenceColumns = listOf(column.name),
                            ),
                        ),
                    ),
                )
        }
    },
)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class FaireLegacyMultiImageColumnLinesheetMapperConfigProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
) : LinesheetMapperConfigProvider {
    override fun get(locale: LocaleKey, currency: CurrencyUnit): MapperConfig {
        val localizationContext = MapperLocalizationContext(
            locale = locale,
            stringTranslator = stringTranslator,
            currency = currency,
        )

        return MapperConfig(
            name = "Faire Legacy Multi Image Column Linesheet Mapper",
            validations = listOf(),
            transformations = listOf(),
            source = SOURCE_SHEET_CONFIG,
            target = TARGET_SHEET_CONFIG.copy(
                localizedSheetName = { _ -> bulkUploaderLocalizedStrings.getProducts(locale) },
            ),
            supportedInputTypes = listOf(MapperInputParserType.XLSX, MapperInputParserType.CSV),
        ).getLocalized(localizationContext)
    }
}

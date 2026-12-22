package com.faire.catalogs.bulk_products.n41

import com.faire.address.Country
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.common.capitalizeWords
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
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.ADDED_COLUMN_NAMES
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.AVAILABLE_DATE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.BUNDLE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.COUNTRY_OF_ORIGIN_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.FABRIC_CONTENT_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.MULTIPLE_SIZE_OPTION
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.PREORDERABLE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.PREORDERABLE_VALUE
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.PREPACK_SIZE_OPTION
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.SHIP_BY_END_DATE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.SHIP_BY_START_DATE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.SINGLE_SIZE_OPTION
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.SIZE_CATEGORY_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.SIZE_OPTION_TYPE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.SIZE_OPTION_VALUE_COLUMN_NAME
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.STYLE_COLUMN_NAME
import com.faire.mapper.transformation.CopyFirstMatchMapperTransformation
import com.faire.mapper.transformation.CopyMapperTransformation
import com.faire.mapper.transformation.DefaultMapperTransformation
import com.faire.mapper.transformation.ExtractSubstringMapperTransformation
import com.faire.mapper.transformation.MapperTransformationType
import com.faire.mapper.transformation.MapperTransformationType.COPY
import com.faire.mapper.transformation.MapperTransformationType.COPY_FIRST_MATCH
import com.faire.mapper.transformation.MapperTransformationType.DEFAULT
import com.faire.mapper.transformation.MapperTransformationType.EXTRACT_SUBSTRING
import com.faire.mapper.transformation.MapperTransformationType.PRICE_CURRENCY_CONVERSION
import com.faire.mapper.transformation.MapperTransformationType.RETAIL_PRICE
import com.faire.mapper.transformation.MapperTransformationType.STRING_TO_STRING
import com.faire.mapper.transformation.MapperTransformationType.UNIQUE_COLUMN_VALUE_ENFORCER
import com.faire.mapper.transformation.MapperTransformationType.WHOLESALE_PRICE
import com.faire.mapper.transformation.PriceCurrencyConversionMapperTransformation
import com.faire.mapper.transformation.RetailPriceMapperTransformation
import com.faire.mapper.transformation.StringToStringMapperTransformation
import com.faire.mapper.transformation.UniqueColumnValueEnforcerMapperTransformation
import com.faire.mapper.transformation.WholesalePriceMapperTransformation
import com.faire.mapper.validation.ColumnPresentMapperValidation
import com.faire.mapper.validation.MapperValidationType.COLUMN_PRESENT
import com.faire.product.SeasonFilterOption
import org.joda.money.CurrencyUnit

private const val COLOR_COLUMN_NAME = "Color"
private const val DESCRIPTION_COLUMN_NAME = "Description"
private const val PRICE_1_COLUMN_NAME = "Price1"
private const val MSRP_COLUMN_NAME = "MSRP"
private const val SEASON_COLUMN_NAME = "Season"
private const val HS_TARIFF_COLUMN_NAME = "HSTariffNo"
private const val PRODUCT_NAME_MAX_LENGTH = 50
private const val TRAILING_NAME_SEPARATORS = ",;:/&+-("

private val REQUIRED_SOURCE_COLUMNS = listOf(
    sourceColumn(STYLE_COLUMN_NAME, "Style #", "Style Number", "Style No", "Style No.", required = true),
    sourceColumn(COLOR_COLUMN_NAME, "Colour", required = true),
    sourceColumn(SIZE_CATEGORY_COLUMN_NAME, "Size Category", "Size Cat", "Size Code", "Size Scale", required = true),
)

private val SOURCE_SHEET_CONFIG = MapperSheetConfig(
    sheetName = "",
    selector = N41MapperSheetSelector(REQUIRED_SOURCE_COLUMNS),
    columns = REQUIRED_SOURCE_COLUMNS + listOf(
        sourceColumn(BUNDLE_COLUMN_NAME, "PrePack", "Pre-Pack", "Prepack Code"),
        sourceColumn(DESCRIPTION_COLUMN_NAME),
        sourceColumn(PRICE_1_COLUMN_NAME, "Price 1", "Wholesale Price"),
        sourceColumn(MSRP_COLUMN_NAME),
        sourceColumn(AVAILABLE_DATE_COLUMN_NAME, "Available Date", "Avail Date", "Availability Date"),
        sourceColumn(COUNTRY_OF_ORIGIN_COLUMN_NAME, "Country of Origin", "Origin"),
        sourceColumn(FABRIC_CONTENT_COLUMN_NAME, "Fabric Content", "Fab Content"),
        sourceColumn(SEASON_COLUMN_NAME),
        sourceColumn(HS_TARIFF_COLUMN_NAME, "HS Tariff", "HS Tariff No", "Tariff No"),
    ) + ADDED_COLUMN_NAMES.map { MapperColumnConfig(name = it, type = STRING) },
)

private val COUNTRY_ALIASES = mapOf(
    "CHI" to Country.CHN,
    "UK" to Country.GBR,
)

private val SPRING_SUMMER_SEASON_CODE = Regex("SS[0-9]*", RegexOption.IGNORE_CASE)
private val FALL_WINTER_SEASON_CODE = Regex("FW[0-9]*", RegexOption.IGNORE_CASE)
private val LOWERCASE_LETTER = Regex("\\p{IsLowercase}")

private val WHOLESALE_PRICE_COLUMNS = listOf(
    CurrencyUnit.USD to ProductColumnIdentifier.USD_PRICE_WHOLESALE,
    CurrencyUnit.CAD to ProductColumnIdentifier.CAD_PRICE_WHOLESALE,
    CurrencyUnit.EUR to ProductColumnIdentifier.EUR_PRICE_WHOLESALE,
    CurrencyUnit.GBP to ProductColumnIdentifier.GBP_PRICE_WHOLESALE,
    CurrencyUnit.AUD to ProductColumnIdentifier.AUD_PRICE_WHOLESALE,
)

private val RETAIL_PRICE_COLUMNS = listOf(
    CurrencyUnit.USD to ProductColumnIdentifier.USD_PRICE_RETAIL,
    CurrencyUnit.CAD to ProductColumnIdentifier.CAD_PRICE_RETAIL,
    CurrencyUnit.EUR to ProductColumnIdentifier.EUR_PRICE_RETAIL,
    CurrencyUnit.GBP to ProductColumnIdentifier.GBP_PRICE_RETAIL,
    CurrencyUnit.AUD to ProductColumnIdentifier.AUD_PRICE_RETAIL,
)

/**
 * Maps a catalog export from N41, the wholesale ERP many apparel brands export their line sheets from, onto the bulk
 * upload template, one product per N41 style.
 *
 * Each row keeps its N41 style in the [ProductColumnIdentifier.STYLE_CODE] column. N41 brands name photos after the
 * style, and a one-colour style has a single SKU, so photo matching cannot work the style out from the SKUs and two
 * styles such as `ZZ1001` and `ZZ1001-VR` would otherwise compete for the same photos. The same column tells apart
 * two styles that share a description when product names are made unique. It is one extra column, headed
 * `info_style_code` like the other mapped columns, whose values the importer ignores.
 *
 * The mapper normalizes all-caps exports while preserving casing in names and colours with any lowercase letters.
 * This keeps acronyms and brand spellings intact. Long names are shortened deterministically because the importer
 * groups colour rows and detects re-uploads by name.
 *
 * The mapper keeps valid season options, converts recognized season codes, and leaves other season values blank.
 * It uses the template's locale-specific country names so these optional values don't force products into draft.
 */
fun n41LinesheetMapperConfig(
    stringTranslator: StringTranslator,
    locale: LocaleKey,
    currency: CurrencyUnit,
    productNameColumn: String,
    sheetName: String,
): MapperConfig {
    return MapperConfig(
        name = "N41",
        validations = listOf(),
        transformations = listOf(
            MapperOperationConfig.of(
                type = UNIQUE_COLUMN_VALUE_ENFORCER,
                parameters = UniqueColumnValueEnforcerMapperTransformation.Parameters(
                    primaryReferenceColumn = productNameColumn,
                    secondaryReferenceColumn = ProductColumnIdentifier.STYLE_CODE.value,
                    ignoreConsecutiveRows = true,
                ),
            ),
        ),
        source = SOURCE_SHEET_CONFIG,
        target = MapperSheetConfig(
            sheetName = sheetName,
            selector = MapperSheetSelector(),
            iterator = MapperSheetIteratorType.N41,
            columns = targetColumns(productNameColumn, stringTranslator, locale),
        ),
        supportedInputTypes = listOf(MapperInputParserType.XLSX, MapperInputParserType.CSV),
    ).getLocalized(
        MapperLocalizationContext(locale = locale, stringTranslator = stringTranslator, currency = currency),
    )
}

/**
 * Whether [cellValue] names a column the N41 template reads, by its canonical name or an alias, so callers can tell a
 * known N41 column name apart from free text a brand typed into the same cell.
 */
internal fun isN41SourceColumnName(cellValue: String): Boolean {
    return SOURCE_SHEET_CONFIG.columns.any { it.matchesInputColumnName(cellValue) }
}

private fun targetColumns(
    productNameColumn: String,
    stringTranslator: StringTranslator,
    locale: LocaleKey,
): List<MapperColumnConfig> {
    return listOf(
        MapperColumnConfig(
            name = productNameColumn,
            type = STRING,
            referenceNames = listOf(DESCRIPTION_COLUMN_NAME, STYLE_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = COPY_FIRST_MATCH,
                    parameters = CopyFirstMatchMapperTransformation.Parameters(
                        referenceColumns = listOf(DESCRIPTION_COLUMN_NAME, STYLE_COLUMN_NAME),
                        predicate = { it.isNotBlank() },
                    ),
                ),
                MapperOperationConfig.of(
                    type = EXTRACT_SUBSTRING,
                    parameters = ExtractSubstringMapperTransformation.Parameters(
                        referenceColumn = DESCRIPTION_COLUMN_NAME,
                        extract = { it.titleCaseAllCaps().truncateN41ProductName() },
                    ),
                ),
            ),
        ),
        defaultColumn(ProductColumnIdentifier.SELLING_METHOD, "xlsx_bulk_uploader.by_the_item_selling_method"),
        MapperColumnConfig(name = ProductColumnIdentifier.CASE_QUANTITY.value, type = STRING),
        defaultColumn(ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY, "1"),
        copyColumn(ProductColumnIdentifier.SKU, STYLE_COLUMN_NAME, COLOR_COLUMN_NAME, separator = "-"),
        defaultColumn(ProductColumnIdentifier.OPTION_1_NAME, "product.default_variation.color.name"),
        MapperColumnConfig(
            name = ProductColumnIdentifier.OPTION_1_VALUE.value,
            type = STRING,
            referenceNames = listOf(COLOR_COLUMN_NAME),
            transformations = listOf(
                MapperOperationConfig.of(
                    type = EXTRACT_SUBSTRING,
                    parameters = ExtractSubstringMapperTransformation.Parameters(
                        referenceColumn = COLOR_COLUMN_NAME,
                        extract = { it.titleCaseAllCaps() },
                    ),
                ),
            ),
        ),
        stringToStringColumn(
            ProductColumnIdentifier.OPTION_2_NAME,
            SIZE_OPTION_TYPE_COLUMN_NAME,
            sizeOptionNames(stringTranslator, locale),
            localizeValues = false,
        ),
        copyColumn(ProductColumnIdentifier.OPTION_2_VALUE, SIZE_OPTION_VALUE_COLUMN_NAME),
        stringToStringColumn(
            ProductColumnIdentifier.MADE_IN_COUNTRY,
            COUNTRY_OF_ORIGIN_COLUMN_NAME,
            countryOptionNames(stringTranslator, locale),
            localizeValues = false,
        ),
        copyColumn(ProductColumnIdentifier.FABRIC_CONTENT, FABRIC_CONTENT_COLUMN_NAME),
        seasonColumn(),
        copyColumn(ProductColumnIdentifier.TARIFF_CODE, HS_TARIFF_COLUMN_NAME),
        stringToStringColumn(
            ProductColumnIdentifier.PREORDERABLE,
            PREORDERABLE_COLUMN_NAME,
            mapOf(PREORDERABLE_VALUE to "xlsx_bulk_uploader.editable_boolean_column.true_value"),
            localizeValues = true,
        ),
        copyColumn(ProductColumnIdentifier.SHIP_BY_START_DATE, SHIP_BY_START_DATE_COLUMN_NAME),
        copyColumn(ProductColumnIdentifier.SHIP_BY_END_DATE, SHIP_BY_END_DATE_COLUMN_NAME),
    ) + WHOLESALE_PRICE_COLUMNS.map { (currency, column) -> wholesalePriceColumn(column, currency) } +
        RETAIL_PRICE_COLUMNS.map { (currency, column) -> retailPriceColumn(column, currency) } +
        copyColumn(ProductColumnIdentifier.STYLE_CODE, STYLE_COLUMN_NAME)
}

private fun sizeOptionNames(stringTranslator: StringTranslator, locale: LocaleKey): Map<String, String> {
    val size = stringTranslator.get(locale, "product.default_variation.size.name")
    return mapOf(
        PREPACK_SIZE_OPTION to "$size|${stringTranslator.get(locale, "xlsx_bulk_uploader.data_options.prepack_v2")}",
        MULTIPLE_SIZE_OPTION to "$size|${stringTranslator.get(locale, "xlsx_bulk_uploader.data_options.multiple")}",
        SINGLE_SIZE_OPTION to size,
    )
}

private fun countryOptionNames(stringTranslator: StringTranslator, locale: LocaleKey): Map<String, String> {
    val namesByCountry = Country.entries.flatMap { country ->
        val optionName = stringTranslator.getCountryName(locale, country)
        listOf(
            country.iso3166alpha2.name,
            country.iso3166alpha3.name,
            country.longName,
            country.longName.uppercase(),
        ).map { it to optionName }
    }
    return namesByCountry.toMap() + COUNTRY_ALIASES.mapValues { (_, country) ->
        stringTranslator.getCountryName(locale, country)
    }
}

private fun seasonColumn(): MapperColumnConfig {
    return MapperColumnConfig(
        name = ProductColumnIdentifier.SEASON.value,
        type = STRING,
        referenceNames = listOf(SEASON_COLUMN_NAME),
        transformations = listOf(
            MapperOperationConfig.of(
                type = EXTRACT_SUBSTRING,
                parameters = ExtractSubstringMapperTransformation.Parameters(
                    referenceColumn = SEASON_COLUMN_NAME,
                    extract = { input ->
                        val season = input.trim()
                        val option = SeasonFilterOption.entries.firstOrNull { it.value.equals(season, ignoreCase = true) }
                        option?.value ?: when {
                            SPRING_SUMMER_SEASON_CODE.matches(season) -> SeasonFilterOption.SPRING_SUMMER.value
                            FALL_WINTER_SEASON_CODE.matches(season) -> SeasonFilterOption.FALL_WINTER.value
                            else -> ""
                        }
                    },
                ),
            ),
        ),
    )
}

private fun wholesalePriceColumn(column: ProductColumnIdentifier, currency: CurrencyUnit): MapperColumnConfig {
    return MapperColumnConfig(
        name = column.value,
        type = STRING,
        referenceNames = listOf(PRICE_1_COLUMN_NAME, MSRP_COLUMN_NAME),
        transformations = listOf(
            MapperOperationConfig.of(
                type = WHOLESALE_PRICE,
                parameters = WholesalePriceMapperTransformation.Parameters(
                    referenceColumn = MSRP_COLUMN_NAME,
                    wholesaleReferenceColumn = PRICE_1_COLUMN_NAME,
                ),
            ),
            priceCurrencyConversion(currency),
        ),
    )
}

private fun retailPriceColumn(column: ProductColumnIdentifier, currency: CurrencyUnit): MapperColumnConfig {
    return MapperColumnConfig(
        name = column.value,
        type = STRING,
        referenceNames = listOf(MSRP_COLUMN_NAME, PRICE_1_COLUMN_NAME),
        transformations = listOf(
            MapperOperationConfig.of(
                type = RETAIL_PRICE,
                parameters = RetailPriceMapperTransformation.Parameters(
                    referenceColumn = PRICE_1_COLUMN_NAME,
                    retailReferenceColumn = MSRP_COLUMN_NAME,
                ),
            ),
            priceCurrencyConversion(currency),
        ),
    )
}

private fun priceCurrencyConversion(currency: CurrencyUnit): MapperOperationConfig<MapperTransformationType> {
    return MapperOperationConfig.of(
        type = PRICE_CURRENCY_CONVERSION,
        parameters = PriceCurrencyConversionMapperTransformation.Parameters(
            priceColumn = PRICE_1_COLUMN_NAME,
            currencyColumn = null,
            targetCurrency = currency,
            converterOverride = converterOverride(currency),
        ),
    )
}

private fun converterOverride(currency: CurrencyUnit): ((CurrencyUnit, String) -> String)? {
    if (currency == CurrencyUnit.USD) return null
    return { userCurrency, price -> if (userCurrency == currency) price else "" }
}

private fun sourceColumn(name: String, vararg aliases: String, required: Boolean = false): MapperColumnConfig {
    val acceptedNames = (listOf(name) + aliases).joinToString("|") { Regex.escape(it) }
    return MapperColumnConfig(
        name = name,
        type = STRING,
        nameRegex = Regex("(?i)^\\s*($acceptedNames)\\s*$"),
        validations = if (required) {
            listOf(
                MapperOperationConfig.of(
                    type = COLUMN_PRESENT,
                    parameters = ColumnPresentMapperValidation.Parameters(columnId = name),
                ),
            )
        } else {
            listOf()
        },
    )
}

private fun defaultColumn(column: ProductColumnIdentifier, defaultValue: String): MapperColumnConfig {
    return MapperColumnConfig(
        name = column.value,
        type = STRING,
        transformations = listOf(
            MapperOperationConfig.of(
                type = DEFAULT,
                parameters = DefaultMapperTransformation.Parameters(defaultValue = defaultValue),
            ),
        ),
    )
}

private fun copyColumn(
    column: ProductColumnIdentifier,
    vararg referenceColumns: String,
    separator: String = " ",
): MapperColumnConfig {
    return MapperColumnConfig(
        name = column.value,
        type = STRING,
        referenceNames = referenceColumns.toList(),
        transformations = listOf(copy(*referenceColumns, separator = separator)),
    )
}

private fun copy(vararg referenceColumns: String, separator: String = " "): MapperOperationConfig<MapperTransformationType> {
    return MapperOperationConfig.of(
        type = COPY,
        parameters = CopyMapperTransformation.Parameters(
            referenceColumns = referenceColumns.toList(),
            separator = separator,
        ),
    )
}

private fun stringToStringColumn(
    column: ProductColumnIdentifier,
    referenceColumn: String,
    sourceToTargetMap: Map<String, String>,
    localizeValues: Boolean,
): MapperColumnConfig {
    return MapperColumnConfig(
        name = column.value,
        type = STRING,
        referenceNames = listOf(referenceColumn),
        transformations = listOf(
            MapperOperationConfig.of(
                type = STRING_TO_STRING,
                parameters = StringToStringMapperTransformation.Parameters(
                    referenceColumn = referenceColumn,
                    sourceToTargetMap = sourceToTargetMap,
                    defaultValue = null,
                    localizeValues = localizeValues,
                ),
            ),
        ),
    )
}

private fun String.titleCaseAllCaps(): String {
    return if (LOWERCASE_LETTER.containsMatchIn(this)) this else capitalizeWords()
}

internal fun String.truncateN41ProductName(): String {
    if (length <= PRODUCT_NAME_MAX_LENGTH) return this

    val prefix = take(PRODUCT_NAME_MAX_LENGTH)
    val boundary = if (this[PRODUCT_NAME_MAX_LENGTH].isWhitespace()) {
        PRODUCT_NAME_MAX_LENGTH
    } else {
        prefix.indexOfLast { it.isWhitespace() }
    }
    if (boundary < 0) return prefix

    return prefix.take(boundary)
        .trimEnd { it.isWhitespace() || it in TRAILING_NAME_SEPARATORS }
        .ifEmpty { prefix }
}

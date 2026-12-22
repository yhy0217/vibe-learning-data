package com.faire.catalogs.bulk_products.n41

import com.faire.address.Country
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.NoopStringTranslator
import com.faire.localization.StringTranslator
import com.faire.mapper.Mapper
import com.faire.mapper.MapperContext
import com.faire.mapper.MapperModule
import com.faire.mapper.MapperResult
import com.faire.mapper.common.MapperOperationConfig
import com.faire.mapper.common.MapperOperationContext
import com.faire.mapper.config.MapperConfig
import com.faire.mapper.input.MapperInputParserType
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.COUNTRY_OF_ORIGIN_COLUMN_NAME
import com.faire.mapper.transformation.ExtractSubstringMapperTransformation
import com.faire.mapper.transformation.MapperTransformationResult
import com.faire.mapper.transformation.MapperTransformationType
import com.faire.mapper.transformation.StringToStringMapperTransformation
import com.faire.money.MoneyChanger
import com.faire.test.throwingProxy
import com.faire.vendor.portkey.PortkeyClient
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.sheets.WritableSheet
import com.google.inject.AbstractModule
import com.google.inject.Guice
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class N41LinesheetMapperConfigTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "BLUE SHIRT|Blue Shirt",
            "NAVY BLUE|Navy Blue",
            "Made in USA|Made in USA",
            "XL Tote|XL Tote",
            "iPhone Case|iPhone Case",
            "navy blue|navy blue",
            "é XL|é XL",
            "𐐨 XL|𐐨 XL",
            "123-45 / 6|123-45 / 6",
        ],
    )
    fun `title cases only values without lowercase letters in either column`(input: String, expected: String) {
        val translator = NoopStringTranslator()
        val config = csvMapperConfig(translator)
        val csv = """
            Style,Color,Size Cat.,Description
            ST100,$input,S-M-L,$input
        """.trimIndent()

        val sheet = mapSheet(createMapper(translator), config, csv)

        assertThat(mappedColumn(sheet, ProductColumnIdentifier.PRODUCT_NAME_ENGLISH)).containsExactly(expected)
        assertThat(mappedColumn(sheet, ProductColumnIdentifier.OPTION_1_VALUE)).containsExactly(expected)
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "Short Name -|Short Name -",
            "Brushed Cotton Utility Jacket With Oversized Patch|Brushed Cotton Utility Jacket With Oversized Patch",
            "Brushed Cotton Utility Jacket With Oversized Patch Pockets|Brushed Cotton Utility Jacket With Oversized Patch",
            "Brushed Cotton Utility Jacket With Oversized, - Pockets For Daily Wear|Brushed Cotton Utility Jacket With Oversized",
        ],
    )
    fun `cuts long product names at word boundaries without changing shorter names`(input: String, expected: String) {
        assertThat(input.truncateN41ProductName()).isEqualTo(expected)
    }

    @ParameterizedTest
    @ValueSource(chars = [',', ';', ':', '/', '&', '+', '-', '('])
    fun `trims trailing separators and whitespace`(separator: Char) {
        val name = "Brushed Cotton Utility Jacket With Oversized"
        val description = "$name$separator\tPockets For Daily Wear"

        assertThat(description.truncateN41ProductName()).isEqualTo(name)
    }

    @Test
    fun `hard cuts a single long word`() {
        assertThat("a".repeat(60).truncateN41ProductName()).isEqualTo("a".repeat(50))
    }

    @Test
    fun `uses the original prefix when trimming would leave an empty name`() {
        val prefix = " -".repeat(25)

        assertThat("$prefix word".truncateN41ProductName()).isEqualTo(prefix)
    }

    @Test
    fun `maps both colours to the same name on repeat uploads and distinguishes colliding styles`() {
        val translator = NoopStringTranslator()
        val config = csvMapperConfig(translator)
        val transformations = config.transformations + (config.source.columns + config.target.columns)
            .flatMap { it.transformations }
        assertThat(transformations.map { it.type }).doesNotContain(MapperTransformationType.PRODUCT_NAME_SHORTENER)

        val mapper = createMapper(translator)
        val csv = """
            Style,Color,Size Cat.,Description
            ST100,Navy,S-M-L,brushed cotton utility jacket with oversized patch pockets for everyday wear
            ST100,Red,S-M-L,brushed cotton utility jacket with oversized patch pockets for everyday wear
            ST200,Black,S-M-L,brushed cotton utility jacket with oversized patch details and contrast stitching
        """.trimIndent()

        val firstUpload = mappedColumn(mapSheet(mapper, config, csv), ProductColumnIdentifier.PRODUCT_NAME_ENGLISH)
        val secondUpload = mappedColumn(mapSheet(mapper, config, csv), ProductColumnIdentifier.PRODUCT_NAME_ENGLISH)

        val name = "brushed cotton utility jacket with oversized patch"
        assertThat(firstUpload).containsExactly(name, name, "$name #2")
        assertThat(secondUpload).isEqualTo(firstUpload)
    }

    @ParameterizedTest
    @CsvSource(
        "Spring/Summer, Spring/Summer",
        "fall/winter, Fall/Winter",
        "Resort, Resort",
        "Pre-Fall, Pre-Fall",
        "core, Core",
        "' core ', Core",
        "SS27, Spring/Summer",
        "FW26, Fall/Winter",
        "SS26, Spring/Summer",
        "ss27, Spring/Summer",
        "fW, Fall/Winter",
        "SS, Spring/Summer",
        "' SS2027 ', Spring/Summer",
        "ALL, ''",
        "TBD, ''",
        "'', ''",
        "HOL26, ''",
        "Resort26, ''",
        "SS27X, ''",
        "FW 26, ''",
    )
    fun `keeps valid season options and maps recognized codes to canonical text`(input: String, expected: String) {
        val result = ExtractSubstringMapperTransformation().transform(
            config = columnTransformation(ProductColumnIdentifier.SEASON, LocaleKey.ENGLISH, NoopStringTranslator()),
            context = cellContext("Season", input),
        )

        assertThat(result).isEqualTo(MapperTransformationResult.Success(expected))
    }

    @Test
    fun `maps every country to its template option name in English and French`() {
        val translator = FakeEnglishStringTranslator()
        val englishConfig = columnTransformation(ProductColumnIdentifier.MADE_IN_COUNTRY, LocaleKey.ENGLISH, translator)
        val frenchConfig = columnTransformation(ProductColumnIdentifier.MADE_IN_COUNTRY, LocaleKey.FRENCH, translator)
        val transformation = StringToStringMapperTransformation()

        assertThat(Country.entries).allSatisfy { country ->
            val context = cellContext(COUNTRY_OF_ORIGIN_COLUMN_NAME, country.iso3166alpha3.name)

            assertThat(transformation.transform(englishConfig, context)).describedAs("English name for %s", country)
                .isEqualTo(MapperTransformationResult.Success(translator.getCountryName(LocaleKey.ENGLISH, country)))
            assertThat(transformation.transform(frenchConfig, context)).describedAs("French name for %s", country)
                .isEqualTo(MapperTransformationResult.Success(translator.getCountryName(LocaleKey.FRENCH, country)))
        }
    }

    private fun columnTransformation(
        column: ProductColumnIdentifier,
        locale: LocaleKey,
        stringTranslator: StringTranslator,
    ): MapperOperationConfig<MapperTransformationType> {
        val config = mapperConfig(locale, stringTranslator)
        return config.target.columns.single { it.name == column.value }.transformations.single()
    }

    private fun mapperConfig(locale: LocaleKey, stringTranslator: StringTranslator): MapperConfig {
        return n41LinesheetMapperConfig(
            stringTranslator = stringTranslator,
            locale = locale,
            currency = CurrencyUnit.USD,
            productNameColumn = ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value,
            sheetName = "Products",
        )
    }

    private fun csvMapperConfig(translator: StringTranslator): MapperConfig {
        return mapperConfig(LocaleKey.ENGLISH, translator).copy(supportedInputTypes = listOf(MapperInputParserType.CSV))
    }

    private fun createMapper(translator: StringTranslator): Mapper {
        return Guice.createInjector(
            MapperModule,
            object : AbstractModule() {
                override fun configure() {
                    bind(StringTranslator::class.java).toInstance(translator)
                    bind(Clock::class.java).toInstance(TestClock())
                    bind(MoneyChanger::class.java).toInstance(throwingProxy())
                    bind(PortkeyClient::class.java).toInstance(
                        throwingProxy { throw AssertionError("Unexpected Portkey call") },
                    )
                }
            },
        ).getInstance(Mapper::class.java)
    }

    private fun mapSheet(mapper: Mapper, config: MapperConfig, csv: String): WritableSheet {
        val input = csv.byteInputStream().use { mapper.parseInput(config, it) }
        val result = mapper.executeMapping(config, input, MapperContext(brandName = "Test Brand"))
        check(result is MapperResult.Success) { (result as MapperResult.Error).error.message }
        return result.result.sheets.single()
    }

    private fun mappedColumn(sheet: WritableSheet, column: ProductColumnIdentifier): List<String> {
        val columnIndex = sheet.rows.first().cells.single { it.value == column.value }.columnIndex
        return sheet.rows.drop(1).map { row -> row.cells.single { it.columnIndex == columnIndex }.value.toString() }
    }

    private fun cellContext(column: String, value: String): MapperOperationContext {
        val cell = UnvalidatedCell(columnIndex = 0, type = CellType.String, value = value)
        return MapperOperationContext.cells(mapOf(column to cell))
    }
}

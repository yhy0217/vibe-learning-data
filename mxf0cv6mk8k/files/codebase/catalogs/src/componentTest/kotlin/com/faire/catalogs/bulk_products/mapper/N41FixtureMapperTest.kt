package com.faire.catalogs.bulk_products.mapper

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLED_LINESHEET_INGESTION_USER_TEMPLATES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SEASON
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.n41.N41Fixtures
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkUploadDocumentClassification.N41_TEMPLATE
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.nio.charset.Charset

private const val BRAND_NAME = "brand-name"
private const val DOCUMENT_FILE_NAME = "n41-export.csv"

/**
 * Pins what the N41 parser does today with each synthetic layout in [N41Fixtures]. The N41 config is shared through
 * the `-migrating` module, so this suite covers both uploader copies.
 *
 * Several results here are open product decisions rather than settled behaviour: CSV title bands and alias headers
 * not matching, Windows-1252 text being replaced instead of decoded, and a totals row without a style being mapped
 * as a product named after its description instead of surfacing as one validator error row. These tests record
 * today's behaviour, not the intended one; a parser change that settles one of them should update the matching test.
 */
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class N41FixtureMapperTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(LinesheetMapperTestModule)
        .build()

    @Inject
    private lateinit var linesheetMapperService: LinesheetMapperService

    @Inject
    private lateinit var linesheetDocumentUploader: LinesheetDocumentUploader

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val brandToken: Token<BRAND> = Token.generate()

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLED_LINESHEET_INGESTION_USER_TEMPLATES, setOf(N41_TEMPLATE))
        clock.setNow(DateTime(2026, 11, 18, 0, 0, DateTimeZone.UTC))
    }

    @Test
    fun `core export with a blank first row, extra columns and Excel serial dates maps one product per style`() {
        val rows = matchAndMap(N41Fixtures.CORE_EXPORT)

        assertThat(rows.map { it.valueOf(PRODUCT_NAME_ENGLISH) }.distinct())
            .containsExactly("Cotton Crew Tee", "Canvas Tote", "Rib Knit Dress")
        assertThat(rows.map { it.valueOf(SHIP_BY_START_DATE) }).containsOnly("2027-03-01")
        assertThat(rows.map { it.valueOf(SEASON) }).containsOnly("Spring/Summer")
        assertThat(rows.map { it.valueOf(MADE_IN_COUNTRY) }.distinct())
            .containsExactly("China", "United States", "Peru")
    }

    @Test
    fun `maps all caps without changing brand casing or nonletter values`() {
        val csv = """
            Style,Color,Size Cat.,Description
            ZZ1001,NAVY BLUE,S-L,Made in USA
            ZZ1001,Navy BLUE,S-L,Made in USA
            ZZ1002,12-34,S-L,BLUE SHIRT
            ZZ1003,01/02,S-L,123-45
        """.trimIndent()

        val rows = matchAndMap(csv)

        assertThat(rows.map { it.valueOf(PRODUCT_NAME_ENGLISH) to it.valueOf(OPTION_1_VALUE) }).containsExactly(
            "Made in USA" to "Navy Blue",
            "Made in USA" to "Navy BLUE",
            "Blue Shirt" to "12-34",
            "123-45" to "01/02",
        )
    }

    @Test
    fun `export with only the required columns maps without prices or a prepack`() {
        val rows = matchAndMap(N41Fixtures.REQUIRED_COLUMNS_ONLY)

        assertThat(rows.map { it.valueOf(PRODUCT_NAME_ENGLISH) }).containsExactly("Zz1001", "Zz1001", "Zz1002")
        assertThat(rows.map { it.valueOf(OPTION_2_VALUE) }).containsExactly("S, M, L", "S, M, L", "One Size")
        assertThat(rows.map { it.valueOf(USD_PRICE_WHOLESALE) to it.valueOf(USD_PRICE_RETAIL) }).containsOnly("" to "")
    }

    @Test
    fun `known size scales are split and unknown ones are kept as written`() {
        val rows = matchAndMap(N41Fixtures.SIZE_SCALES)

        assertThat(rows.map { it.valueOf(OPTION_2_VALUE) })
            .containsExactly("S, M, L", "2, 4, 6", "XS, S, M", "PETITE", "XSP-XLP")
    }

    @Test
    fun `bundles that fit their scale become prepacks and the rest fall back to open sizes`() {
        val rows = matchAndMap(N41Fixtures.BUNDLES)

        assertThat(rows.map { it.valueOf(OPTION_2_VALUE) }).containsExactly(
            "2-2-2; S-M-L",
            "2-2-2; S-M-L",
            "S, M, L",
            "S, M, L",
            "1-2-1; S-M-L",
            "1-1; S-L",
        )
    }

    @Test
    fun `missing or zero prices are derived from the other price and both missing stay blank`() {
        val rows = matchAndMap(N41Fixtures.PRICES)

        assertThat(rows.map { it.valueOf(USD_PRICE_WHOLESALE) to it.valueOf(USD_PRICE_RETAIL) }).containsExactly(
            "12.50" to "25.00",
            "8.00" to "16.00",
            "15.00" to "30.00",
            "10.00" to "20.00",
            "10.00" to "20.00",
            "" to "",
        )
    }

    @Test
    fun `styles that differ only by a suffix map to separate products with distinct names`() {
        val rows = matchAndMap(N41Fixtures.SUFFIXED_STYLES)

        assertThat(rows.map { it.valueOf(SKU) to it.valueOf(PRODUCT_NAME_ENGLISH) }).containsExactly(
            "ZZ1001-Navy" to "Cotton Crew Tee",
            "ZZ1001P-Navy" to "Cotton Crew Tee #2",
            "ZZ1001-B-Navy" to "Cotton Crew Tee #3",
        )
    }

    @Test
    fun `blank rows are skipped and rows without a style come after the styles`() {
        val rows = matchAndMap(N41Fixtures.TOTALS_AND_BLANK_ROWS)

        assertThat(rows.map { it.valueOf(PRODUCT_NAME_ENGLISH) })
            .containsExactly("Cotton Crew Tee", "Canvas Tote", "Totals")
    }

    @Test
    fun `the latest future available date in any supported format sets the preorder ship window`() {
        val rows = matchAndMap(N41Fixtures.PREORDER_DATES)

        assertThat(rows.map { it.valueOf(SHIP_BY_START_DATE) to it.valueOf(SHIP_BY_END_DATE) }).containsExactly(
            "2027-02-01" to "2027-03-03",
            "2027-02-01" to "2027-03-03",
            "2027-03-01" to "2027-03-31",
            "" to "",
            "" to "",
        )
    }

    @Test
    fun `export spanning several divisions maps like any other export`() {
        val rows = matchAndMap(N41Fixtures.MULTIPLE_DIVISIONS)

        assertThat(rows.map { it.valueOf(SKU) to it.valueOf(PRODUCT_NAME_ENGLISH) }).containsExactly(
            "ZZ1001-Navy" to "Cotton Crew Tee",
            "ZZ2001-Navy" to "Cotton Crew Tee #2",
            "ZZ3001-Navy" to "Kids Jogger",
        )
    }

    @Test
    fun `CSV with the header below three title rows is not matched`() {
        assertNotMatched(N41Fixtures.HEADER_BELOW_THREE_TITLE_ROWS)
    }

    @Test
    fun `CSV with the header below six title rows is not matched`() {
        assertNotMatched(N41Fixtures.HEADER_BELOW_SIX_TITLE_ROWS)
    }

    @Test
    fun `CSV with alias headers is not matched`() {
        assertNotMatched(N41Fixtures.ALIAS_HEADERS)
    }

    @Test
    fun `grid with one column per size is not matched`() {
        assertNotMatched(N41Fixtures.ONE_COLUMN_PER_SIZE)
    }

    @Test
    fun `UPC list without a size category is not matched`() {
        assertNotMatched(N41Fixtures.UPC_LIST)
    }

    @Test
    fun `NuORDER-style export is not matched`() {
        assertNotMatched(N41Fixtures.NUORDER_EXPORT)
    }

    @Test
    fun `Windows-1252 CSV is mapped with its accented characters replaced`() {
        val rows = matchAndMap(N41Fixtures.WINDOWS_1252.toByteArray(Charset.forName("windows-1252")))

        with(rows.single()) {
            assertThat(valueOf(PRODUCT_NAME_ENGLISH)).isEqualTo("Caf\uFFFD Crew Tee")
            assertThat(valueOf(OPTION_1_VALUE)).isEqualTo("Cr\uFFFDme")
        }
    }

    private fun matchAndMap(csv: String): List<Map<String, String>> = matchAndMap(csv.toByteArray())

    private fun matchAndMap(file: ByteArray): List<Map<String, String>> {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, file.inputStream())
        val matchedConfigType = linesheetMapperService.matchConfig(
            locale = LocaleKey.ENGLISH,
            documentToken = documentToken,
            brandShopCurrency = CurrencyUnit.USD,
            brandToken = brandToken,
        )?.first
        assertThat(matchedConfigType).isEqualTo(LinesheetConfigType.N41_LINESHEET)

        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = documentToken,
            configType = LinesheetConfigType.N41_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()
        val headerNames = sheet.rows.first().cells.associate { it.columnIndex to it.value.toString() }
        return sheet.rows
            .asSequence()
            .drop(1)
            .map { row ->
                row.cells.associate { headerNames[it.columnIndex].orEmpty() to it.value?.toString().orEmpty() }
            }
            .toList()
    }

    private fun assertNotMatched(csv: String) {
        val documentToken = linesheetDocumentUploader.upload(DOCUMENT_FILE_NAME, csv.byteInputStream())

        assertThat(
            linesheetMapperService.matchConfig(
                locale = LocaleKey.ENGLISH,
                documentToken = documentToken,
                brandShopCurrency = CurrencyUnit.USD,
                brandToken = brandToken,
            ),
        ).isNull()
    }
}

private fun Map<String, String>.valueOf(column: ProductColumnIdentifier): String = get(column.value).orEmpty()

package com.faire.catalogs.bulk_products.mapper.config

import com.faire.catalogs.bulk_products.LinesheetMapperConfigTestHelper
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.mapper.LinesheetMapperTestModule
import com.faire.catalogs.bulk_products.mapper.config.service.WooCommerceLinesheetMapperConfigProvider
import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.mapper.Mapper
import com.faire.mapper.MapperContext
import com.faire.mapper.MapperResult
import com.faire.mapper.isResultSuccess
import com.faire.mapper.isValidationSuccess
import com.faire.test.FaireTestRule
import com.faire.test_scenario.MapperTestScenario
import com.faire.xlsx.sheets.WritableSheet
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.InputStream

private const val BRAND_NAME = "brand-name"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class WooCommerceLinesheetMapperConfigProviderTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(LinesheetMapperTestModule)
        .build()

    @Inject
    private lateinit var mapper: Mapper

    @Inject
    private lateinit var wooCommerceLinesheetMapperConfigProvider: WooCommerceLinesheetMapperConfigProvider

    @Inject
    private lateinit var linesheetMapperConfigTestHelper: LinesheetMapperConfigTestHelper

    private val brandToken: Token<BRAND> = Token.generate()

    private lateinit var wooCommerceSample: InputStream
    private lateinit var wooCommerceCsvSample: InputStream
    private lateinit var wooCommerceSampleDuplicatedNames: InputStream

    @Before
    fun setup() {
        val testScenario = MapperTestScenario.Factory.create()

        wooCommerceSample = testScenario.wooCommerceSample
        wooCommerceSampleDuplicatedNames = testScenario.wooCommerceSampleDuplicatedNames
        wooCommerceSample.reset()

        wooCommerceCsvSample = testScenario.wooCommerceCsvSample
    }

    @Test
    fun `Woo Commerce config maps the product fields`() {
        val sheet = mapWooCommerceSheet(wooCommerceSample)

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 18,
            expectedNumColumns = 35,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_NAME_ENGLISH.value,
            columnIndex = 0,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.STATUS_V2.value,
            columnIndex = 1,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH.value,
            columnIndex = 2,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SELLING_METHOD.value,
            columnIndex = 3,
            expectedColumnValue = "By the item",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY.value,
            columnIndex = 5,
            expectedColumnValue = "1",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WEIGHT.value,
            columnIndex = 6,
            expectedColumnValue = "0.8",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
            columnIndex = 7,
            expectedColumnValue = "kg",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_LENGTH.value,
            columnIndex = 8,
            expectedColumnValue = "7.2",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WIDTH.value,
            columnIndex = 9,
            expectedColumnValue = "4.3",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_HEIGHT.value,
            columnIndex = 10,
            expectedColumnValue = "6.7",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT.value,
            columnIndex = 11,
            expectedColumnValue = "cm",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_STATUS.value,
            columnIndex = 12,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SKU.value,
            columnIndex = 13,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_1_NAME.value,
            columnIndex = 14,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_1_VALUE.value,
            columnIndex = 15,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_2_NAME.value,
            columnIndex = 16,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_2_VALUE.value,
            columnIndex = 17,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_3_NAME.value,
            columnIndex = 18,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_3_VALUE.value,
            columnIndex = 19,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            columnIndex = 20,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            columnIndex = 21,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            columnIndex = 22,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
            columnIndex = 23,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            columnIndex = 24,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
            columnIndex = 25,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            columnIndex = 26,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
            columnIndex = 27,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            columnIndex = 28,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
            columnIndex = 29,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MXN_PRICE_RETAIL.value,
            columnIndex = 30,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MXN_PRICE_WHOLESALE.value,
            columnIndex = 31,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_IMAGE.value,
            columnIndex = 32,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_IMAGES.value,
            columnIndex = 33,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            columnIndex = 34,
            headerOnly = true,
        )
    }

    @Test
    fun `WooCommerce config maps correctly with duplicated names`() {
        val sheet = mapWooCommerceSheet(wooCommerceSampleDuplicatedNames)

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 6,
            expectedNumColumns = 35,
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 1,
            expectedValues = listOf(
                "Cold Brew Pack",
                "Published",
                "Description 1",
                "By the item",
                "1",
                "",
                "oz",
                "",
                "",
                "",
                "in",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "10",
                "5.00",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "https://www.faire.com/img1.jpg",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 2,
            expectedValues = listOf(
                "Tea Sample Kit",
                "Published",
                "Description 2",
                "By the item",
                "1",
                "",
                "oz",
                "",
                "",
                "",
                "in",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "10",
                "5.00",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "https://www.faire.com/img2.jpg",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 3,
            expectedValues = listOf(
                "Cold Brew Pack #2",
                "Published",
                "Description 3",
                "By the item",
                "1",
                "",
                "oz",
                "",
                "",
                "",
                "in",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "10",
                "5.00",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "https://www.faire.com/img3.jpg",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 4,
            expectedValues = listOf(
                "Mission Pack",
                "Published",
                "Description 4",
                "By the item",
                "1",
                "",
                "oz",
                "",
                "",
                "",
                "in",
                "Published",
                "",
                "Coffee #1",
                "Colombia",
                "Coffee #2",
                "Colombia",
                "Coffee #3",
                "Colombia",
                "12",
                "6.00",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "https://www.faire.com/img4.jpg",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 5,
            expectedValues = listOf(
                "Mission Pack",
                "Published",
                "Description 4",
                "By the item",
                "1",
                "",
                "oz",
                "",
                "",
                "",
                "in",
                "Published",
                "",
                "Coffee #1",
                "Guatemala",
                "Coffee #2",
                "Guatemala",
                "Coffee #3",
                "Guatemala",
                "12",
                "6.00",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "https://www.faire.com/img4.jpg",
                "",
            ),
        )
    }

    @Test
    fun `Woo Commerce CSV file can be mapped`() {
        val sheet = mapWooCommerceSheet(wooCommerceCsvSample)

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 40,
            expectedNumColumns = 35,
        )
    }

    @Test
    fun `Woo Commerce weight units that are plural will be made singular`() {
        val pluralWeightSample =
            ResourceReader.readBytes("mapper/woo_commerce_sample_plural_weight_unit.xlsx")
                .inputStream()

        val sheet = mapWooCommerceSheet(pluralWeightSample)

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 4,
            expectedNumColumns = 35,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
            columnIndex = 7,
            expectedColumnValue = "lb",
        )
    }

    @Test
    fun `new line characters are removed correctly WooCommerce csv`() {
        val sheet = mapWooCommerceSheet(wooCommerceCsvSample)

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 40,
            expectedNumColumns = 35,
        )

        assertThat(sheet.rows[1].cells[2].value).isEqualTo(
            """
        Robin is a 5-panel winter cap made of corduroy with an extra warm plush lining. It comes in 5 different sizes for babies and kids up to 14 years. The oregon model comes in orange, pink and yellow shades. It features our new sustainable visor made of corn starch and our signature snake-logo on the front label. The cap has ear flaps and can be tied with a ribbon.

        – made of premium german corduroy (upcycled)
        – lining in organic cotton plush (made in Italy)
        – ear flaps with ribbon
        – sustainable soft-visor made of corn starch
        – from 6 M to 14 Y
        – handmade in Germany
            """.trimIndent(),
        )
    }

    private fun mapWooCommerceSheet(input: InputStream): WritableSheet {
        val config = wooCommerceLinesheetMapperConfigProvider.get(LocaleKey.ENGLISH, CurrencyUnit.USD)
        val parsedInput = mapper.parseInput(config, input)

        assertThat(mapper.validateInput(config, parsedInput)).isValidationSuccess()

        val result = mapper.executeMapping(
            config = config,
            input = parsedInput,
            context = MapperContext(brandName = BRAND_NAME, brandToken = brandToken),
        )
        assertThat(result).isResultSuccess()

        return (result as MapperResult.Success).result.sheets.single()
    }
}

package com.faire.catalogs.bulk_products.mapper.config

import com.faire.catalogs.bulk_products.LinesheetMapperConfigTestHelper
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.mapper.LinesheetDocumentUploader
import com.faire.catalogs.bulk_products.mapper.LinesheetMapperTestModule
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.test.FaireTestRule
import com.faire.test_scenario.MapperTestScenario
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.InputStream

private const val BRAND_NAME = "brand-name"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EtsyLinesheetMapperConfigProviderTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(LinesheetMapperTestModule)
        .build()

    @Inject
    private lateinit var linesheetDocumentUploader: LinesheetDocumentUploader

    @Inject
    private lateinit var linesheetMapperService: LinesheetMapperService

    @Inject
    private lateinit var linesheetMapperConfigTestHelper: LinesheetMapperConfigTestHelper

    private lateinit var etsySample: InputStream
    private lateinit var etsySampleCsv: InputStream
    private lateinit var etsySampleDuplicatedNames: InputStream
    private lateinit var etsySampleEmptyVariantValues: InputStream

    private val brandToken: Token<BRAND> = Token.generate()

    @Before
    fun setup() {
        val testScenario = MapperTestScenario.Factory.create()

        etsySample = testScenario.etsySample
        etsySample.reset()

        etsySampleDuplicatedNames = testScenario.etsySampleDuplicatedNames
        etsySampleDuplicatedNames.reset()

        etsySampleEmptyVariantValues = testScenario.etsySampleEmptyVariantValues
        etsySampleEmptyVariantValues.reset()

        etsySampleCsv = testScenario.etsyCSVSample
    }

    @Test
    fun `Etsy CSV file can be mapped`() {
        val wooCommerceDocument = linesheetDocumentUploader.upload("etsy-sample.csv", etsySampleCsv)
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = wooCommerceDocument,
            configType = LinesheetConfigType.ETSY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 29,
            expectedNumColumns = 26,
        )
    }

    @Test
    fun `Etsy still capitalizes mixed case variation names and values`() {
        val csv = """
            TITLE,DESCRIPTION,PRICE,CURRENCY_CODE,QUANTITY,VARIATION 1 NAME,VARIATION 1 VALUES
            Tote,Canvas tote,10.00,USD,4,coLOR,iPhone Blue
        """.trimIndent()
        val documentToken = linesheetDocumentUploader.upload("etsy-options.csv", csv.byteInputStream())
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = documentToken,
            configType = LinesheetConfigType.ETSY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        assertThat(sheet.rows).hasSize(2)
        with(linesheetMapperConfigTestHelper) {
            assertColumn(
                sheet = sheet,
                expectedColumnName = ProductColumnIdentifier.OPTION_1_NAME.value,
                columnIndex = 6,
                expectedColumnValue = "Color|Multiple",
            )
            assertColumn(
                sheet = sheet,
                expectedColumnName = ProductColumnIdentifier.OPTION_1_VALUE.value,
                columnIndex = 7,
                expectedColumnValue = "Iphone blue",
            )
        }
    }

    @Test
    fun `ETSY config maps correctly`() {
        val etsyDocument = linesheetDocumentUploader.upload("etsy-template.xlsx", etsySample)
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = etsyDocument,
            configType = LinesheetConfigType.ETSY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        // current sample sheet has 1 header row and 20 data rows
        // one of the rows was split into 2 rows
        // header row has 17 cells
        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 29,
            expectedNumColumns = 26,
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
            expectedColumnValue = "Published",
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
            columnIndex = 4,
            expectedColumnValue = "1",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SKU.value,
            columnIndex = 5,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_1_NAME.value,
            columnIndex = 6,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_1_VALUE.value,
            columnIndex = 7,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_2_NAME.value,
            columnIndex = 8,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_2_VALUE.value,
            columnIndex = 9,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_3_NAME.value,
            columnIndex = 10,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_3_VALUE.value,
            columnIndex = 11,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            columnIndex = 12,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            columnIndex = 13,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            columnIndex = 14,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
            columnIndex = 15,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            columnIndex = 16,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
            columnIndex = 17,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            columnIndex = 18,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
            columnIndex = 19,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            columnIndex = 20,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
            columnIndex = 21,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MXN_PRICE_RETAIL.value,
            columnIndex = 22,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MXN_PRICE_WHOLESALE.value,
            columnIndex = 23,
            headerOnly = true,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_IMAGES.value,
            columnIndex = 24,
        )

        // when variants are not empty, the inventory count is not copied
        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            columnIndex = 25,
            headerOnly = true,
        )
    }

    @Test
    fun `ETSY config maps correctly with duplicated names`() {
        val etsyDocument = linesheetDocumentUploader.upload("etsy-template-duplicated-names.xlsx", etsySampleDuplicatedNames)
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = etsyDocument,
            configType = LinesheetConfigType.ETSY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 7,
            expectedNumColumns = 26,
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 1,
            expectedValues = listOf(
                "Candle 1",
                "Published",
                "Description 1",
                "By the item",
                "1",
                "Scent|Multiple",
                "Variation 1",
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
                "https://www.faire.com/img1.jpg",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 2,
            expectedValues = listOf(
                "Candle 1 #2",
                "Published",
                "Description 2",
                "By the item",
                "1",
                "Scent|Multiple",
                "Variation 2",
                "15",
                "7.50",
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
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 3,
            expectedValues = listOf(
                "Candle 1 #3",
                "Published",
                "Description 3",
                "By the item",
                "1",
                "Scent|Multiple",
                "Variation 3",
                "20",
                "10.00",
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
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 4,
            expectedValues = listOf(
                "Candle 2",
                "Published",
                "Description 4",
                "By the item",
                "1",
                "Scent|Multiple",
                "Variation 4",
                "25",
                "12.50",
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
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 5,
            expectedValues = listOf(
                "Candle 2 #2",
                "Published",
                "Description 5",
                "By the item",
                "1",
                "Scent|Multiple",
                "Variation 5",
                "30",
                "15.00",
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
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 6,
            expectedValues = listOf(
                "Candle 3",
                "Published",
                "Description 6",
                "By the item",
                "1",
                "Scent|Multiple",
                "Variation 6",
                "35",
                "17.50",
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
            ),
        )
    }

    @Test
    fun `ETSY config maps with inventory count when no variants`() {
        val etsyDocument = linesheetDocumentUploader.upload(
            fileName = "etsy-template-without-variants.xlsx",
            content = etsySampleEmptyVariantValues,
        )
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = etsyDocument,
            configType = LinesheetConfigType.ETSY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 7,
            expectedNumColumns = 26,
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 1,
            expectedValues = listOf(
                "Candle 1",
                "Published",
                "Description 1",
                "By the item",
                "1",
                "Scent|Multiple",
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
                "https://www.faire.com/img1.jpg",
                "52",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 2,
            expectedValues = listOf(
                "Candle 1 #2",
                "Published",
                "Description 2",
                "By the item",
                "1",
                "Scent|Multiple",
                "",
                "15",
                "7.50",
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
                "64",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 3,
            expectedValues = listOf(
                "Candle 1 #3",
                "Published",
                "Description 3",
                "By the item",
                "1",
                "Scent|Multiple",
                "",
                "20",
                "10.00",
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
                "34",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 4,
            expectedValues = listOf(
                "Candle 2",
                "Published",
                "Description 4",
                "By the item",
                "1",
                "Scent|Multiple",
                "",
                "25",
                "12.50",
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
                "163",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 5,
            expectedValues = listOf(
                "Candle 2 #2",
                "Published",
                "Description 5",
                "By the item",
                "1",
                "Scent|Multiple",
                "",
                "30",
                "15.00",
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
                "235",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 6,
            expectedValues = listOf(
                "Candle 3",
                "Published",
                "Description 6",
                "By the item",
                "1",
                "Scent|Multiple",
                "",
                "35",
                "17.50",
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
                "123",
            ),
        )
    }
}

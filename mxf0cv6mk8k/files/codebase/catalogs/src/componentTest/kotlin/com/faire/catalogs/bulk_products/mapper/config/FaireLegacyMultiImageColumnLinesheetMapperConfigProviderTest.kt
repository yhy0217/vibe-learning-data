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
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET
import com.faire.test.FaireTestRule
import com.faire.test_scenario.MapperTestScenario
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.InputStream

private const val BRAND_NAME = "brand-name"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class FaireLegacyMultiImageColumnLinesheetMapperConfigProviderTest {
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

    private lateinit var faireLegacyMultiImageColumnSample: InputStream

    private val brandToken: Token<BRAND> = Token.generate()

    @Before
    fun setup() {
        val testScenario = MapperTestScenario.Factory.create()

        faireLegacyMultiImageColumnSample = testScenario.faireLegacyMultiImageColumnSample
    }

    @Test
    fun `FaireLegacyMultiImageColumn config maps the product fields`() {
        val faireLegacyDocument = linesheetDocumentUploader.upload("faire-legacy.xlsx", faireLegacyMultiImageColumnSample)
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = faireLegacyDocument,
            configType = FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 9,
            expectedNumColumns = 66,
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
            expectedColumnName = ProductColumnIdentifier.PRODUCT_TOKEN.value,
            columnIndex = 2,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_TYPE.value,
            columnIndex = 3,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH.value,
            columnIndex = 4,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SELLING_METHOD.value,
            columnIndex = 5,
            expectedColumnValue = "Open sizing",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_QUANTITY.value,
            columnIndex = 6,
            expectedColumnValue = "1",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY.value,
            columnIndex = 7,
            expectedColumnValue = "1",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WEIGHT.value,
            columnIndex = 8,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WEIGHT_UNIT.value,
            columnIndex = 9,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_LENGTH.value,
            columnIndex = 10,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_WIDTH.value,
            columnIndex = 11,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_HEIGHT.value,
            columnIndex = 12,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT.value,
            columnIndex = 13,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_WEIGHT.value,
            columnIndex = 14,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_WEIGHT_UNIT.value,
            columnIndex = 15,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_LENGTH.value,
            columnIndex = 16,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_WIDTH.value,
            columnIndex = 17,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_HEIGHT.value,
            columnIndex = 18,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CASE_DIMENSIONS_UNIT.value,
            columnIndex = 19,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_STATUS.value,
            columnIndex = 20,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SKU.value,
            columnIndex = 21,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GTIN.value,
            columnIndex = 22,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_1_NAME.value,
            columnIndex = 23,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_1_VALUE.value,
            columnIndex = 24,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_2_NAME.value,
            columnIndex = 25,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_2_VALUE.value,
            columnIndex = 26,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_3_NAME.value,
            columnIndex = 27,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_3_VALUE.value,
            columnIndex = 28,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_PRICE_WHOLESALE.value,
            columnIndex = 29,
            expectedColumnValue = "23.6",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_PRICE_RETAIL.value,
            columnIndex = 30,
            expectedColumnValue = "43.00",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_PRICE_WHOLESALE.value,
            columnIndex = 31,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_PRICE_RETAIL.value,
            columnIndex = 32,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_PRICE_WHOLESALE.value,
            columnIndex = 33,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_PRICE_RETAIL.value,
            columnIndex = 34,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_PRICE_WHOLESALE.value,
            columnIndex = 35,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_PRICE_RETAIL.value,
            columnIndex = 36,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_PRICE_WHOLESALE.value,
            columnIndex = 37,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_PRICE_RETAIL.value,
            columnIndex = 38,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.OPTION_IMAGE.value,
            columnIndex = 39,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PREORDERABLE.value,
            columnIndex = 40,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SHIP_BY_START_DATE.value,
            columnIndex = 41,
            expectedColumnValue = "2025-09-01",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.SHIP_BY_END_DATE.value,
            columnIndex = 42,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ORDER_BY_DATE.value,
            columnIndex = 43,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE.value,
            columnIndex = 44,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.PRODUCT_IMAGES.value,
            columnIndex = 45,
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.MADE_IN_COUNTRY.value,
            columnIndex = 46,
            expectedColumnValue = "Peru",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_TESTER_PRICE.value,
            columnIndex = 47,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_TESTER_PRICE.value,
            columnIndex = 48,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_TESTER_PRICE.value,
            columnIndex = 49,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_TESTER_PRICE.value,
            columnIndex = 50,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_TESTER_PRICE.value,
            columnIndex = 51,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.HAS_CUSTOMIZATION.value,
            columnIndex = 52,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS.value,
            columnIndex = 53,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT.value,
            columnIndex = 54,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CUSTOMIZATION_MOQ.value,
            columnIndex = 55,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.USD_CUSTOMIZATION_CHARGE.value,
            columnIndex = 56,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CAD_CUSTOMIZATION_CHARGE.value,
            columnIndex = 57,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.GBP_CUSTOMIZATION_CHARGE.value,
            columnIndex = 58,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.EUR_CUSTOMIZATION_CHARGE.value,
            columnIndex = 59,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.AUD_CUSTOMIZATION_CHARGE.value,
            columnIndex = 60,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK.value,
            columnIndex = 61,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ON_HAND_INVENTORY.value,
            columnIndex = 62,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL.value,
            columnIndex = 63,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.RESTOCK_DATE.value,
            columnIndex = 64,
            expectedColumnValue = "",
        )

        linesheetMapperConfigTestHelper.assertColumn(
            sheet = sheet,
            expectedColumnName = ProductColumnIdentifier.TARIFF_CODE.value,
            columnIndex = 65,
            expectedColumnValue = "",
        )
    }
}

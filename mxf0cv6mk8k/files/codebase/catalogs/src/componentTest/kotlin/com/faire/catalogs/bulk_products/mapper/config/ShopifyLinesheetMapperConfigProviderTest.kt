package com.faire.catalogs.bulk_products.mapper.config

import com.faire.catalogs.bulk_products.LinesheetMapperConfigTestHelper
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.mapper.LinesheetDocumentUploader
import com.faire.catalogs.bulk_products.mapper.LinesheetMapperTestModule
import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.SHOPIFY_LINESHEET
import com.faire.test.FaireTestRule
import com.faire.xlsx.sheets.WritableSheet
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.InputStream

private const val BRAND_NAME = "brand-name"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ShopifyLinesheetMapperConfigProviderTest {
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

    private lateinit var shopifySample: InputStream
    private lateinit var shopifyDuplicateProductNamesSample: InputStream

    private val brandToken: Token<BRAND> = Token.generate()

    @Before
    fun setup() {
        val testScenario = ShopifyMapperTestScenario.Factory.create()

        shopifySample = testScenario.shopifySample
        shopifySample.reset()

        shopifyDuplicateProductNamesSample = testScenario.shopifyDuplicateProductNamesSample
        shopifyDuplicateProductNamesSample.reset()
    }

    @Test
    fun `Shopify config maps the product fields`() {
        val shopifyDocument = linesheetDocumentUploader.upload("shopify-template.xlsx", shopifySample)
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = shopifyDocument,
            configType = SHOPIFY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 7,
            expectedNumColumns = 36,
        )

        assertShopifyMapperOutputHeaders(sheet)

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 1,
            expectedValues = listOf(
                "Example T-Shirt",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "3629",
                "g",
                "",
                "Size",
                "Lithograph - Height: 9\" x Width: 12\"",
                "",
                "",
                "",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "12345670",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 2,
            expectedValues = listOf(
                "Example T-Shirt",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "200",
                "g",
                "example-shirt-s",
                "Size",
                "Small",
                "",
                "",
                "",
                "",
                "19.99",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "",
                "12345670",
            ),
        )
        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 3,
            expectedValues = listOf(
                "Example T-Shirt",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "200",
                "g",
                "example-shirt-m",
                "Size",
                "Medium",
                "",
                "",
                "",
                "",
                "19.99",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "",
                "12345670",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 4,
            expectedValues = listOf(
                "Example Pants",
                "Unpublished",
                "Sample pants description.",
                "By the item",
                "1",
                "1250",
                "g",
                "",
                "Size",
                "Jeans, W32H34",
                "",
                "",
                "",
                "",
                "49.99",
                "25.00",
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
                "https://burst.shopifycdn.com/photos/distressed-kids-jeans.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/distressed-kids-jeans.jpg?width=5000",
                "",
                "12345670",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 5,
            expectedValues = listOf(
                "Example Hat",
                "Unpublished",
                "Sample hat description.",
                "By the item",
                "1",
                "275",
                "g",
                "",
                "Size",
                "Grey",
                "",
                "",
                "",
                "",
                "17.99",
                "9.00",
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
                "https://burst.shopifycdn.com/photos/kids-beanie.jpg?width=5000 https://burst.shopifycdn.com/photos/kids-beanie.jpg?width=5000",
                "",
                "12345670",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 6,
            expectedValues = listOf(
                "Example Scarf",
                "Unpublished",
                "Sample scarf description.",
                "By the item",
                "1",
                "130",
                "g",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "13.99",
                "7.00",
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
                "https://burst.shopifycdn.com/photos/kids-beanie.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/kids-beanie.jpg?width=5000",
                "",
                "",
            ),
        )
    }

    @Test
    fun `products with same name will be made non-unique when not consecutive in input`() {
        val shopifyDocument = linesheetDocumentUploader.upload(
            fileName = "shopify-duplicate-names-template.xlsx",
            content = shopifyDuplicateProductNamesSample,
        )
        val sheet = linesheetMapperService.mapLinesheet(
            locale = LocaleKey.ENGLISH,
            brandName = BRAND_NAME,
            brandToken = brandToken,
            documentToken = shopifyDocument,
            configType = SHOPIFY_LINESHEET,
            brandShopCurrency = CurrencyUnit.USD,
        )!!.single()

        linesheetMapperConfigTestHelper.assertSheet(
            sheet = sheet,
            expectedNumRows = 6,
            expectedNumColumns = 36,
        )

        assertShopifyMapperOutputHeaders(sheet)

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 1,
            expectedValues = listOf(
                "Example T-Shirt",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "3629",
                "g",
                "",
                "Size",
                "Lithograph - Height: 9\" x Width: 12\"",
                "",
                "",
                "",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 2,
            expectedValues = listOf(
                "Example T-Shirt",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "200",
                "g",
                "example-shirt-s",
                "Size",
                "Small",
                "",
                "",
                "",
                "",
                "19.99",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 3,
            expectedValues = listOf(
                "Example Pants",
                "Unpublished",
                "Sample pants description.",
                "By the item",
                "1",
                "1250",
                "g",
                "",
                "Size",
                "Jeans, W32H34",
                "",
                "",
                "",
                "",
                "49.99",
                "25.00",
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
                "https://burst.shopifycdn.com/photos/distressed-kids-jeans.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/distressed-kids-jeans.jpg?width=5000",
                "",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 4,
            expectedValues = listOf(
                "Example T-Shirt #2",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "3629",
                "g",
                "",
                "Size",
                "Lithograph - Height: 9\" x Width: 12\"",
                "",
                "",
                "",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "",
            ),
        )

        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 5,
            expectedValues = listOf(
                "Example T-Shirt #3",
                "Published",
                "Sample t-shirt description.",
                "By the item",
                "1",
                "3629",
                "g",
                "",
                "Size",
                "Lithograph - Height: 9\" x Width: 12\"",
                "",
                "",
                "",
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
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "https://burst.shopifycdn.com/photos/green-t-shirt.jpg?width=5000",
                "",
                "",
            ),
        )
    }

    private fun assertShopifyMapperOutputHeaders(sheet: WritableSheet) {
        linesheetMapperConfigTestHelper.assertRow(
            sheet = sheet,
            rowIndex = 0,
            expectedValues = listOf(
                PRODUCT_NAME_ENGLISH.value,
                STATUS_V2.value,
                PRODUCT_DESCRIPTION_ENGLISH.value,
                SELLING_METHOD.value,
                CASE_QUANTITY.value,
                MINIMUM_ORDER_QUANTITY.value,
                ITEM_WEIGHT.value,
                ITEM_WEIGHT_UNIT.value,
                ITEM_LENGTH.value,
                ITEM_WIDTH.value,
                ITEM_HEIGHT.value,
                ITEM_DIMENSIONS_UNIT.value,
                OPTION_STATUS.value,
                SKU.value,
                OPTION_1_NAME.value,
                OPTION_1_VALUE.value,
                OPTION_2_NAME.value,
                OPTION_2_VALUE.value,
                OPTION_3_NAME.value,
                OPTION_3_VALUE.value,
                USD_PRICE_RETAIL.value,
                USD_PRICE_WHOLESALE.value,
                CAD_PRICE_RETAIL.value,
                CAD_PRICE_WHOLESALE.value,
                EUR_PRICE_RETAIL.value,
                EUR_PRICE_WHOLESALE.value,
                GBP_PRICE_RETAIL.value,
                GBP_PRICE_WHOLESALE.value,
                AUD_PRICE_RETAIL.value,
                AUD_PRICE_WHOLESALE.value,
                MXN_PRICE_RETAIL.value,
                MXN_PRICE_WHOLESALE.value,
                OPTION_IMAGE.value,
                PRODUCT_IMAGES.value,
                ON_HAND_INVENTORY.value,
                GTIN.value,
            ),
        )
    }
}

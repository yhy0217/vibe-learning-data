package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.BrandShopifySettings.OrderPaymentType
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.faire.brand.admin.AdminGetBrandSummaryAction
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class AdminGetBrandSummaryActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var adminGetBrandSummaryAction: AdminGetBrandSummaryAction

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: String

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken.id
    }

    @Test
    fun `Admin get summary returns correct default settings`() {
        val expectedSettings = RetailerPosBrandLinkSettings(
            push_orders = true,
            orderCancellationSyncPreference = OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
            fulfillmentSyncPreference = FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION,
            automatic_sku_matching = true,
            inventory_sync = false,
            pushPrices = true,
            priceSyncPreferenceSelection = PRICE_SYNC_PRESERVE_MARGIN_SYNCING,
            order_tags = listOf("Faire", "Wholesale"),
            deduct_tester_inventory = false,
            shopify_settings = BrandShopifySettings(
                order_payment = OrderPaymentType.PAID,
                order_commission = BrandShopifySettings.OrderCommissionType.AS_NOTE,
                order_name = BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN,
                shareShopifyPerformanceDataWithFaire = false,
            ),
            retail_price_conversion_setting = PriceConversionSetting(
                percentage = 100,
            ),
            wholesale_price_conversion_setting = PriceConversionSetting(
                percentage = 50,
            ),
            defaultCaseSize = 1,
            defaultMinOrderQuantity = 1,
            inventorySyncMode = PosLocationInventorySyncMode.ALL_LOCATIONS,
            importProductsToFaireAs = BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED,
            contentSync = false,
            contentSyncFieldSettings = RetailerPosBrandLinkSettings.ContentSyncFieldSettings(
                pushNames = false,
                pushDescriptions = false,
                pushImages = false,
                pushSku = false,
                pushUpc = false,
                pushHarmonizedSystemCode = false,
                pushWeight = false,
                pushCountryOfOrigin = false,
            ),
            sellingMethod = RetailerPosBrandLinkSettings.SellingMethod.UNIT,
            outOfStockPolicySync = true,
        )

        assertThat(adminGetBrandSummaryAction.handleRequest(brandToken).summary!!.settings!!)
            .isEqualTo(expectedSettings)
    }
}

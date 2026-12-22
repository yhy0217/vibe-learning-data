package com.faire.shop_integration.shopify_sales_channel

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isNotFound
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.persistence.Transactor
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.retailers.pos.internal.GetShopifyWidgetAppProxyEnablementInternalRequest
import com.faire.shop_integration.RevertGoLiveWholesaleStorefrontResponse
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.internal.InternalGetShopifyWidgetAppProxyEnabledBlockingServer
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandWidgetClient
import com.faire.test.shop_integration.clients.faire.FakeBrandWidgetClient.SetBrandWidgetAddedToSiteCall
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class RevertGoLiveWholesaleStorefrontActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var goLiveWholesaleStorefrontAction: GoLiveWholesaleStorefrontAction

    @Inject
    private lateinit var revertGoLiveWholesaleStorefrontAction: RevertGoLiveWholesaleStorefrontAction

    @Inject
    private lateinit var internalGetShopifyWidgetAppProxyEnabledBlockingServer: InternalGetShopifyWidgetAppProxyEnabledBlockingServer

    @Inject
    private lateinit var brandWidgetClient: FakeBrandWidgetClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `hides the storefront proxy page and moves the widget to shopify install pending`() {
        goLive()
        brandWidgetClient.setBrandWidgetAddedToSiteCalls.clear()

        val response = revertGoLive()

        with(response) {
            assertThat(isConfigurableWholesaleStorefrontEnabled).isFalse()
            assertThat(widgetStatus).isEqualTo(ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING)
        }
        assertThat(brandWidgetClient.setBrandWidgetAddedToSiteCalls).containsExactly(
            SetBrandWidgetAddedToSiteCall(
                brandToken = brandPosTester.brandToken,
                targetWidgetStatus = ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING,
                source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
            ),
        )
        assertThat(findWidgetSetting()!!.storefrontProxyPageEnabled).isFalse()
        assertThat(isStorefrontProxyPageVisible()).isFalse()
    }

    @Test
    fun `returns the widget status crm leaves the widget in`() {
        goLive()
        brandWidgetClient.setBrandWidgetAddedToSiteStatus = ConfigurableWidgetStatus.NOT_ADDED

        val response = revertGoLive()

        assertThat(response.widgetStatus).isEqualTo(ConfigurableWidgetStatus.NOT_ADDED)
    }

    @Test
    fun `keeps the existing widget app proxy setting`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(enabled = true)
        goLive()

        revertGoLive()

        with(findWidgetSetting()!!) {
            assertThat(storefrontProxyPageEnabled).isFalse()
            assertThat(appProxyEnabled).isTrue()
        }
    }

    @Test
    fun `is idempotent`() {
        goLive()
        revertGoLive()
        val versionAfterFirstCall = findWidgetSetting()!!.version

        val response = revertGoLive()

        assertThat(response.isConfigurableWholesaleStorefrontEnabled).isFalse()
        assertThat(findWidgetSetting()!!.version).isEqualTo(versionAfterFirstCall)
        assertThat(isStorefrontProxyPageVisible()).isFalse()
    }

    @Test
    fun `does not create a widget setting when the storefront never went live`() {
        val response = revertGoLive()

        assertThat(response.isConfigurableWholesaleStorefrontEnabled).isFalse()
        assertThat(findWidgetSetting()).isNull()
    }

    @Test
    fun `hides the storefront proxy page even when updating the widget status fails`() {
        goLive()
        brandWidgetClient.setBrandWidgetAddedToSiteException = notFound("Brand not found")

        assertThatThrownBy { revertGoLive() }.isNotFound("Brand not found")

        assertThat(isStorefrontProxyPageVisible()).isFalse()
    }

    private fun goLive() {
        brandPosTester.inBrandLinkScope { goLiveWholesaleStorefrontAction.goLive() }
    }

    private fun revertGoLive(): RevertGoLiveWholesaleStorefrontResponse =
        brandPosTester.inBrandLinkScope { revertGoLiveWholesaleStorefrontAction.revertGoLive() }

    private fun findWidgetSetting(): WidgetSettingSnapshot? = transactor.callPrimaryReadOnly { session ->
        val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandPosTester.brandToken)!!
        FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
            session = session,
            brandLinkToken = dbBrandLink.token,
        )?.let { dbSetting ->
            WidgetSettingSnapshot(
                appProxyEnabled = dbSetting.appProxyEnabled,
                storefrontProxyPageEnabled = dbSetting.configurableWholesaleStorefrontEnabled,
                version = dbSetting.version,
            )
        }
    }

    private fun isStorefrontProxyPageVisible(): Boolean =
        internalGetShopifyWidgetAppProxyEnabledBlockingServer.GetShopifyWidgetAppProxyEnabledInternal(
            GetShopifyWidgetAppProxyEnablementInternalRequest(
                merchantId = brandPosTester.posMerchantId,
                configurableWholesaleStorefront = true,
            ),
        ).isConfigurableWholesaleStorefrontEnabled!!
}

private data class WidgetSettingSnapshot(
    val appProxyEnabled: Boolean,
    val storefrontProxyPageEnabled: Boolean,
    val version: Long,
)

package com.faire.shop_integration.shopify_sales_channel

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.api.isUnavailable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.proto.data.ApiError
import com.faire.proto.languages.Language
import com.faire.retailers.pos.internal.GetShopifyWidgetAppProxyEnablementInternalRequest
import com.faire.shop_integration.GoLiveWholesaleStorefrontResponse
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.internal.InternalGetShopifyWidgetAppProxyEnabledBlockingServer
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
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
internal class GoLiveWholesaleStorefrontActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var goLiveWholesaleStorefrontAction: GoLiveWholesaleStorefrontAction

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
    fun `enables the storefront and marks the widget added to site for the shop's brand`() {
        val response = goLive()

        with(response) {
            assertThat(isConfigurableWholesaleStorefrontEnabled).isTrue()
            assertThat(widgetStatus).isEqualTo(ConfigurableWidgetStatus.ADDED_TO_SITE)
        }
        assertThat(brandWidgetClient.setBrandWidgetAddedToSiteCalls).containsExactly(
            SetBrandWidgetAddedToSiteCall(
                brandToken = brandPosTester.brandToken,
                targetWidgetStatus = ConfigurableWidgetStatus.ADDED_TO_SITE,
                source = SetBrandWidgetAddedToSiteRequest.Source.SHOPIFY_WHOLESALE_STOREFRONT,
                defaultCopyLocaleKey = LocaleKey(country = null, language = Language.ENG),
            ),
        )
        with(findSetting()!!) {
            assertThat(configurableWholesaleStorefrontEnabled).isTrue()
            assertThat(appProxyEnabled).isFalse()
        }
        assertThat(isStorefrontRouteEnabled()).isTrue()
    }

    @Test
    fun `passes the Shopify store's primary locale as the default copy locale`() {
        setShopLocale("fr")

        goLive()

        assertThat(brandWidgetClient.setBrandWidgetAddedToSiteCalls.single().defaultCopyLocaleKey)
            .isEqualTo(LocaleKey(country = null, language = Language.FRA))
    }

    @Test
    fun `passes no default copy locale when the store locale is missing`() {
        setShopLocale(null)

        goLive()

        assertThat(brandWidgetClient.setBrandWidgetAddedToSiteCalls.single().defaultCopyLocaleKey).isNull()
    }

    @Test
    fun `passes no default copy locale when the store locale is not a known language`() {
        setShopLocale("zz")

        goLive()

        assertThat(brandWidgetClient.setBrandWidgetAddedToSiteCalls.single().defaultCopyLocaleKey).isNull()
    }

    @Test
    fun `keeps the existing widget app proxy setting`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(enabled = true)

        goLive()

        with(findSetting()!!) {
            assertThat(configurableWholesaleStorefrontEnabled).isTrue()
            assertThat(appProxyEnabled).isTrue()
        }
    }

    @Test
    fun `is idempotent`() {
        goLive()
        val versionAfterFirstCall = findSetting()!!.version

        val response = goLive()

        assertThat(response.isConfigurableWholesaleStorefrontEnabled).isTrue()
        assertThat(findSetting()!!.version).isEqualTo(versionAfterFirstCall)
        assertThat(isStorefrontRouteEnabled()).isTrue()
    }

    @Test
    fun `does not enable the storefront when marking the widget fails`() {
        brandWidgetClient.setBrandWidgetAddedToSiteException = notFound("Brand not found")

        assertThatThrownBy { goLive() }.isNotFound("Brand not found")

        assertThat(findSetting()).isNull()
        assertThat(isStorefrontRouteEnabled()).isFalse()
    }

    @Test
    fun `fails with the CRM service error code and does not enable the storefront when the default page is not saved`() {
        brandWidgetClient.setBrandWidgetAddedToSiteException = ApiException.internalServiceException(
            ApiError(
                statusCode = 503,
                statusType = "Service Unavailable",
                message = "Couldn't save the default wholesale page",
                serviceErrorCode = "DEFAULT_PAGE_SAVE_FAILED",
            ),
        )

        assertThatThrownBy { goLive() }.isUnavailable("Couldn't save the default wholesale page").satisfies {
            assertThat((it as ApiException).error.serviceErrorCode).isEqualTo("DEFAULT_PAGE_SAVE_FAILED")
        }

        assertThat(findSetting()).isNull()
        assertThat(isStorefrontRouteEnabled()).isFalse()
    }

    @Test
    fun `does not enable the storefront when the brand has no configurable widget`() {
        brandWidgetClient.setBrandWidgetAddedToSiteStatus = ConfigurableWidgetStatus.NOT_ADDED

        assertThatThrownBy { goLive() }.isConflict("Brand has no configurable widget to go live with")

        assertThat(findSetting()).isNull()
        assertThat(isStorefrontRouteEnabled()).isFalse()
    }

    private fun goLive(): GoLiveWholesaleStorefrontResponse = brandPosTester.inBrandLinkScope { goLiveWholesaleStorefrontAction.goLive() }

    private fun setShopLocale(shopLocale: String?) {
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandPosTester.posLinkToken!!)
            dbPosLink.shopLocale = shopLocale
            session.save(dbPosLink)
        }
    }

    private fun findSetting(): WidgetSetting? = transactor.callPrimaryReadOnly { session ->
        val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandPosTester.brandToken)!!
        FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
            session = session,
            brandLinkToken = dbBrandLink.token,
        )?.let { dbSetting ->
            WidgetSetting(
                appProxyEnabled = dbSetting.appProxyEnabled,
                configurableWholesaleStorefrontEnabled = dbSetting.configurableWholesaleStorefrontEnabled,
                version = dbSetting.version,
            )
        }
    }

    private fun isStorefrontRouteEnabled(): Boolean =
        internalGetShopifyWidgetAppProxyEnabledBlockingServer.GetShopifyWidgetAppProxyEnabledInternal(
            GetShopifyWidgetAppProxyEnablementInternalRequest(
                merchantId = brandPosTester.posMerchantId,
                configurableWholesaleStorefront = true,
            ),
        ).isConfigurableWholesaleStorefrontEnabled!!
}

private data class WidgetSetting(
    val appProxyEnabled: Boolean,
    val configurableWholesaleStorefrontEnabled: Boolean,
    val version: Long,
)

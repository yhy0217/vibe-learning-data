package com.faire.shop_integration.link.internal

import com.faire.api.isIllegalArgumentException
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.GetShopifyWidgetAppProxyEnablementInternalRequest
import com.faire.shop_integration.GetShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.faire.brand.widget.FaireDirectShopifyWidgetSettingQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class InternalGetShopifyWidgetAppProxyEnabledBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var internalGetShopifyWidgetAppProxyEnabledBlockingServer: InternalGetShopifyWidgetAppProxyEnabledBlockingServer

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
    fun `throw when passing no merchant ID to rpc`() {
        assertThatThrownBy {
            internalGetShopifyWidgetAppProxyEnabledBlockingServer.GetShopifyWidgetAppProxyEnabledInternal(
                GetShopifyWidgetAppProxyEnablementInternalRequest(merchantId = null),
            )
        }.isIllegalArgumentException().hasMessageEndingWith("Merchant ID is required")
    }

    @Test
    fun `returns app proxy enabled status for linked brand`() {
        val response = getAppProxyEnabledStatus(brandPosTester.posMerchantId)

        // Initially, app proxy should be disabled by default
        assertThat(response.isEnabled).isFalse()
    }

    @Test
    fun `returns app proxy enabled status for unlinked brand`() {
        val response = getAppProxyEnabledStatus(brandPosTester.posMerchantId)

        // For unlinked brands, app proxy should also be disabled
        assertThat(response.isEnabled).isFalse()
    }

    @Test
    fun `returns enabled when the preview brand token matches the linked brand while app proxy is disabled`() {
        val response = getAppProxyEnabledStatus(
            merchantId = brandPosTester.posMerchantId,
            previewBrandToken = brandPosTester.brandToken.id,
        )

        assertThat(response.isEnabled).isTrue()
    }

    @Test
    fun `returns disabled when the preview brand token does not match the linked brand`() {
        val response = getAppProxyEnabledStatus(
            merchantId = brandPosTester.posMerchantId,
            previewBrandToken = Token.generate<BRAND>().id,
        )

        assertThat(response.isEnabled).isFalse()
    }

    @Test
    fun `returns disabled when the preview brand token is blank`() {
        val response = getAppProxyEnabledStatus(
            merchantId = brandPosTester.posMerchantId,
            previewBrandToken = "",
        )

        assertThat(response.isEnabled).isFalse()
    }

    @Test
    fun `configurable wholesale storefront check ignores the existing widget app proxy setting`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(enabled = true)

        val storefrontResponse = getAppProxyEnabledStatus(
            merchantId = brandPosTester.posMerchantId,
            configurableWholesaleStorefront = true,
        )
        val widgetResponse = getAppProxyEnabledStatus(brandPosTester.posMerchantId)

        assertThat(storefrontResponse.isConfigurableWholesaleStorefrontEnabled).isFalse()
        assertThat(widgetResponse.isEnabled).isTrue()
    }

    @Test
    fun `configurable wholesale storefront check returns enabled when the storefront setting is on`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(enabled = false)
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandPosTester.brandToken)!!
            val dbSetting = FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
                session = session,
                brandLinkToken = dbBrandLink.token,
            )!!
            dbSetting.configurableWholesaleStorefrontEnabled = true
            session.update(dbSetting)
        }

        val storefrontResponse = getAppProxyEnabledStatus(
            merchantId = brandPosTester.posMerchantId,
            configurableWholesaleStorefront = true,
        )
        val widgetResponse = getAppProxyEnabledStatus(brandPosTester.posMerchantId)

        assertThat(storefrontResponse.isConfigurableWholesaleStorefrontEnabled).isTrue()
        assertThat(widgetResponse.isEnabled).isFalse()
    }

    @Test
    fun `configurable wholesale storefront check returns enabled when the preview brand token matches`() {
        val response = getAppProxyEnabledStatus(
            merchantId = brandPosTester.posMerchantId,
            previewBrandToken = brandPosTester.brandToken.id,
            configurableWholesaleStorefront = true,
        )

        assertThat(response.isConfigurableWholesaleStorefrontEnabled).isTrue()
        assertThat(response.isEnabled).isNull()
    }

    @Test
    fun `throws not found for an unlinked merchant even when a preview brand token is given`() {
        assertThatThrownBy {
            getAppProxyEnabledStatus(
                merchantId = "unlinked-merchant",
                previewBrandToken = brandPosTester.brandToken.id,
            )
        }.isNotFound()
    }

    private fun getAppProxyEnabledStatus(
        merchantId: String,
        previewBrandToken: String? = null,
        configurableWholesaleStorefront: Boolean? = null,
    ): GetShopifyWidgetAppProxyEnablementResponse =
        internalGetShopifyWidgetAppProxyEnabledBlockingServer.GetShopifyWidgetAppProxyEnabledInternal(
            request = GetShopifyWidgetAppProxyEnablementInternalRequest(
                merchantId = merchantId,
                previewBrandToken = previewBrandToken,
                configurableWholesaleStorefront = configurableWholesaleStorefront,
            ),
        )
}

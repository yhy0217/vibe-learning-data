package com.faire.shop_integration.shopify_sales_channel

import com.faire.api.ApiException.Companion.notFound
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.proto.brand.widget.ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopifySalesChannelSetting.ENABLE_SHOPIFY_WHOLESALE_STOREFRONT_ONBOARDING_261210
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandWidgetClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class WholesaleStorefrontAutoOpenResolverTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var resolver: WholesaleStorefrontAutoOpenResolver

    @Inject
    private lateinit var brandWidgetClient: FakeBrandWidgetClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandWidgetClient.getBrandWidgetInfoStatus = SHOPIFY_INSTALL_PENDING
    }

    @Test
    fun `auto opens for a brand in first-time onboarding with a pending shopify install`() {
        assertThat(shouldAutoOpen()).isTrue()
    }

    @Test
    fun `does not auto open when the toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_WHOLESALE_STOREFRONT_ONBOARDING_261210, false)

        assertThat(shouldAutoOpen()).isFalse()
    }

    @Test
    fun `does not auto open once the brand saved its preferences`() {
        brandsPosTester.completeIntegrationOnboarding()

        assertThat(shouldAutoOpen()).isFalse()
    }

    @Test
    fun `does not auto open when the brand has no active brand link`() {
        val shouldAutoOpen = resolver.shouldAutoOpenWholesaleStorefront(
            brandToken = brandsPosTester.brandToken,
            brandLinkId = null,
        )

        assertThat(shouldAutoOpen).isFalse()
    }

    @Test
    fun `does not auto open when the brand has no configurator access`() {
        brandWidgetClient.getBrandWidgetInfoException = notFound("Brand not found")

        assertThat(shouldAutoOpen()).isFalse()
    }

    @Test
    fun `does not auto open when the widget info call fails`() {
        brandWidgetClient.getBrandWidgetInfoException = IllegalStateException("crm unavailable")

        assertThat(shouldAutoOpen()).isFalse()
    }

    @ParameterizedTest
    @EnumSource(value = ConfigurableWidgetStatus::class, names = ["SHOPIFY_INSTALL_PENDING"], mode = EnumSource.Mode.EXCLUDE)
    fun `does not auto open when the widget is not pending a shopify install`(widgetStatus: ConfigurableWidgetStatus) {
        brandWidgetClient.getBrandWidgetInfoStatus = widgetStatus

        assertThat(shouldAutoOpen()).isFalse()
    }

    private fun shouldAutoOpen(): Boolean {
        return resolver.shouldAutoOpenWholesaleStorefront(
            brandToken = brandsPosTester.brandToken,
            brandLinkId = brandsPosTester.getBrandLinkId(),
        )
    }
}

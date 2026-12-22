package com.faire.shop_integration.faire.brand.widget

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class GetShopifyWidgetAppProxyEnablementActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `returns false when no setting exists`() {
        val response = brandPosTester.getShopifyWidgetAppProxyEnablement()

        assertThat(response.isEnabled).isFalse()
    }

    @Test
    fun `returns false when setting is explicitly disabled`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(false)

        val response = brandPosTester.getShopifyWidgetAppProxyEnablement()

        assertThat(response.isEnabled).isFalse()
    }

    @Test
    fun `returns true when setting is enabled`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(true)

        val response = brandPosTester.getShopifyWidgetAppProxyEnablement()

        assertThat(response.isEnabled).isTrue()
    }

    @Test
    fun `returns current value after multiple updates`() {
        brandPosTester.updateShopifyWidgetAppProxyEnablement(true)
        assertThat(brandPosTester.getShopifyWidgetAppProxyEnablement().isEnabled).isTrue()

        brandPosTester.updateShopifyWidgetAppProxyEnablement(false)
        assertThat(brandPosTester.getShopifyWidgetAppProxyEnablement().isEnabled).isFalse()

        brandPosTester.updateShopifyWidgetAppProxyEnablement(true)
        assertThat(brandPosTester.getShopifyWidgetAppProxyEnablement().isEnabled).isTrue()
    }
}

package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.brand.widget.ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetBrandOnboardingInformationActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandWidgetClient: FakeBrandWidgetClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `check if brand has non deleted products at Faire`() {
        with(brandsPosTester.getBrandOnboardingInformation()) {
            assertThat(hasNonDeletedProducts).isFalse()
            assertThat(active).isTrue()
            assertThat(isShopPreviewed).isTrue()
            assertThat(shouldAutoOpenWholesaleStorefront).isFalse()
        }

        productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 seed",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
        with(brandsPosTester.getBrandOnboardingInformation()) {
            assertThat(hasNonDeletedProducts).isTrue()
            assertThat(active).isTrue()
            assertThat(isShopPreviewed).isTrue()
        }
    }

    @Test
    fun `auto opens the wholesale storefront for a brand still onboarding with a pending shopify install`() {
        brandsPosTester.resetIntegrationOnboardingStage()
        brandWidgetClient.getBrandWidgetInfoStatus = SHOPIFY_INSTALL_PENDING

        assertThat(brandsPosTester.getBrandOnboardingInformation().shouldAutoOpenWholesaleStorefront).isTrue()
    }
}

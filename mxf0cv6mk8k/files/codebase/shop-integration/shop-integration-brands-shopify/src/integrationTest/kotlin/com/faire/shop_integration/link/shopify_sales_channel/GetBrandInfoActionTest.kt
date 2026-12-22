package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.Brand.PrimaryCategory.FOOD_DRINK
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetBrandInfoActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `get brand primary category`() {
        brandFaireInternalClient.brandPrimaryCategory = APPAREL
        assertThat(brandsPosTester.getBrandInfo().primaryCategory).isEqualTo(APPAREL)

        brandFaireInternalClient.brandPrimaryCategory = FOOD_DRINK
        assertThat(brandsPosTester.getBrandInfo().primaryCategory).isEqualTo(FOOD_DRINK)
    }

    @Test
    fun `get brand owner user's email`() {
        assertThat(brandsPosTester.getBrandInfo().ownerUserEmailAddress)
            .isEqualTo(FakeBrandFaireInternalClient.DEFAULT_USER_EMAIL)
    }

    @Test
    fun `get brand based in`() {
        assertThat(brandsPosTester.getBrandInfo().basedIn).isEqualTo(FakeBrandFaireInternalClient.DEFAULT_BRAND_BASED_IN)
    }
}

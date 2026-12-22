package com.faire.shop_integration.faire.brand.sync.price

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice.INAPPLICABLE
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice.RETAIL
import com.faire.shop_integration.GetBrandSourceOfTruthPriceResponse.SourceOfTruthPrice.WHOLESALE
import com.faire.shop_integration.exception.PosLinkNotFoundException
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class GetBrandSourceOfTruthPriceActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `fetching source of truth for unlinked brand throws exception`() {
        brandsPosTester.unlinkPos()

        assertThatThrownBy {
            brandsPosTester.getBrandSourceOfTruthPrice()
        }.isInstanceOf(PosLinkNotFoundException::class.java)
    }

    @Test
    fun `source of truth for linked brand with push prices disabled is inapplicable`() {
        brandsPosTester.togglePushPrices(false)

        assertThat(
            brandsPosTester.getBrandSourceOfTruthPrice().sourceOfTruthPrice,
        ).isEqualTo(INAPPLICABLE)
    }

    @Test
    fun `source of truth for linked brand with retail price percentage of 100 is retail`() {
        brandsPosTester.togglePushPrices(true)
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 100L,
            wholesalePriceConversionPercentage = 50L,
        )
        assertThat(
            brandsPosTester.getBrandSourceOfTruthPrice().sourceOfTruthPrice,
        ).isEqualTo(RETAIL)
    }

    @Test
    fun `source of truth for linked brand with wholesale price percentage of 100 is wholesale`() {
        brandsPosTester.togglePushPrices(true)
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 200L,
            wholesalePriceConversionPercentage = 100L,
        )
        assertThat(
            brandsPosTester.getBrandSourceOfTruthPrice().sourceOfTruthPrice,
        ).isEqualTo(WHOLESALE)
    }
}

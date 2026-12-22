package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.SUCCEEDED
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.link.brand.DbBrandLink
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetBrandCatalogImportsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandCatalogImportTestHelper: BrandCatalogImportTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `returns past imports even when unlinked`() {
        // create import while linked
        val createdImport = brandsPosTester.createBrandCatalogImport(makeBrandCatalogImport())

        brandsPosTester.unlinkPos()

        assertThat(brandsPosTester.getBrandCatalogImports().map { it.token }).containsExactly(createdImport.token)
    }

    @Test
    fun `returns empty when no brand catalog imports exist`() {
        assertThat(brandsPosTester.getBrandCatalogImports()).isEmpty()
    }

    @Test
    fun `returns imports sorted by created_at time`() {
        val startTime = clock.currentDateTime()
        val times = listOf(
            startTime.plusSeconds(256),
            startTime.plusSeconds(128),
            startTime.plusSeconds(64),
            startTime.plusSeconds(32),
            startTime.plusSeconds(16),
            startTime.plusSeconds(8),
            startTime.plusSeconds(4),
            startTime.plusSeconds(2),
        )
        val createdImports = mutableListOf<BrandCatalogImport>()
        repeat(8) { i ->
            // created at different times in un-sorted order
            clock.setNow(times[i])
            val createdBrandCatalogImport = brandsPosTester.createBrandCatalogImport(makeBrandCatalogImport(i))
            brandCatalogImportTestHelper.advanceBrandCatalogImportTo(
                createdBrandCatalogImport.token!!.toToken(),
                SUCCEEDED,
                brandLinkId,
            )

            createdImports.add(createdBrandCatalogImport)
        }

        val maxResults = 3
        val brandCatalogImports = brandsPosTester.getBrandCatalogImports(maxResults)

        val actualTokens = brandCatalogImports.map { it.token }
        createdImports.sortByDescending { it.created_at!! }
        val expectedTokens = createdImports.take(maxResults).map { it.token }
        assertThat(actualTokens).containsExactlyElementsOf(expectedTokens)
    }

    private fun makeBrandCatalogImport(i: Int = 0): BrandCatalogImport = BrandCatalogImport(
        user_token = "u_haha_$i",
        productCreationLifecycleState = DRAFT,
        productSelectionType = PRODUCT_TAGS,
        product_tags = listOf("haha_$i", "hihi_$i"),
        retail_price_conversion_setting = PriceConversionSetting(percentage = 420),
        wholesale_price_conversion_setting = PriceConversionSetting(),
    )
}

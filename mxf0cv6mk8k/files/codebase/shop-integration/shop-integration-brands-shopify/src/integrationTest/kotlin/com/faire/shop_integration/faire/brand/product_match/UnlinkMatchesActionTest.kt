package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchSearchRequest.StateCategory
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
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
internal class UnlinkMatchesActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `unlink all product option matches`() {
        brandsPosTester.toggleAutomaticProductMatching(false)

        optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester, numberOfVariants = 2)

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.toggleAutomaticProductMatching(true)

        with(brandsPosTester.searchProductOptionMatches()) {
            assertThat(totalResultsByState[StateCategory.LINKED.toString()]).isEqualTo(2L)
            assertThat(totalResultsByState[StateCategory.UNLINKED.toString()]).isEqualTo(0)
        }

        val unlinkResponse = brandsPosTester.directlyCallUnlinkMatchesAction()
        assertThat(unlinkResponse.unlinked_count).isEqualTo(2L)

        with(brandsPosTester.searchProductOptionMatches()) {
            assertThat(totalResultsByState[StateCategory.LINKED.toString()]).isEqualTo(0)
            assertThat(totalResultsByState[StateCategory.UNLINKED.toString()]).isEqualTo(2L)
        }
    }

    @Test
    fun `unlink all does not unlink ignored matches`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val shopifyProduct = shopifyClient.addProduct()

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        brandsPosTester.matchSingle(
            faireProduct.options.single().token!!.toToken(),
            shopifyProduct.variants.single().id.toString(),
            ManualMatchStatus.IGNORED,
        )

        with(brandsPosTester.searchProductOptionMatches()) {
            assertThat(totalResultsByState[StateCategory.IGNORED.toString()]).isNull()
            assertThat(totalResultsByState[StateCategory.LINKED.toString()]).isEqualTo(0)
            assertThat(totalResultsByState[StateCategory.UNLINKED.toString()]).isEqualTo(1)
        }

        val unlinkResponse = brandsPosTester.directlyCallUnlinkMatchesAction()
        assertThat(unlinkResponse.unlinked_count).isEqualTo(0)

        with(brandsPosTester.searchProductOptionMatches()) {
            assertThat(totalResultsByState[StateCategory.IGNORED.toString()]).isNull()
            assertThat(totalResultsByState[StateCategory.LINKED.toString()]).isEqualTo(0)
            assertThat(totalResultsByState[StateCategory.UNLINKED.toString()]).isEqualTo(1)
        }
    }
}

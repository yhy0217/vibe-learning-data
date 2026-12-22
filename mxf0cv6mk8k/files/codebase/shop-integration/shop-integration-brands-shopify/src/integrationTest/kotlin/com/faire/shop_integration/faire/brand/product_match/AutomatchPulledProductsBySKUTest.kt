package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Integration test for the Faire-side trigger path of automatic SKU matching: pulling Faire
 * brand products inserts/updates [com.faire.shop_integration.faire.brand.DbFaireBrandProductOption]
 * rows, which fires [com.faire.shop_integration.faire.brand.FaireBrandProductOptionSkuChangedEntityListener]
 * and, after debouncing, runs the automatic SKU matcher end to end.
 *
 * This is the sole remaining MVIC happy-path test for that ingress; the reconciliation behavior
 * of the matcher itself (duplicate SKUs, removed SKUs, conflicting candidates) is unit/component
 * tested directly against [BrandProductOptionMatcher] in
 * [BrandProductOptionMatcherReplaceMatchesTest], and the Shopify-side trigger
 * ([com.faire.shop_integration.faire.brand.BrandAutomaticSKUMatchingPosSyncEventListener]) has its
 * own dedicated component test.
 *
 * @see [com.faire.shop_integration.faire.brand.product_match.ProductMatchingTest] for general matching behavior.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class AutomatchPulledProductsBySKUTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyWebhookService.toggleWebhooks(true)
        brandLinkId = brandsPosTester.getBrandLinkId()

        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `create product option matches when automatically matching by sku`() {
        val seeded = seedFaireProductWithMatchingShopifyVariant()
        val faireProductOption = seeded.faireProductOption
        val shopifyProductOption = seeded.shopifyProduct.variants.single()

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.toggleAutomaticSkuMatching(false)
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbFaireBrandProductOptionTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(faireProductOption.token)
                assertThat(name).isEqualTo(faireProductOption.name)
                assertThat(display_image_url).isEqualTo(faireProductOption.images.firstOrNull()?.url)
                assertThat(sku).isEqualTo(faireProductOption.brandCode)
                assertThat(lifecycle_state2).isEqualTo(faireProductOption.lifecycleState)
            }
            with(session.createYawnCriteria(DbPosProductOptionTable).uniqueResult()!!) {
                assertThat(external_id).isEqualTo(shopifyProductOption.id.toString())
                assertThat(name).isEqualTo(shopifyProductOption.title)
                assertThat(sku).isEqualTo(faireProductOption.brandCode)
            }
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyProductOption.id.toString())
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SKU)
            }
        }
    }

    private fun seedFaireProductWithMatchingShopifyVariant(
        shopifyProduct: ShopifyProduct = ShopifyProduct(),
    ): SeededSkuMatch {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        val addedShopifyProduct = shopifyClient.addProduct(
            shopifyProduct.copy(
                variants = listOf(ShopifyProductVariant(sku = faireProductOption.brandCode)),
            ),
        )
        return SeededSkuMatch(
            faireProductOption = faireProductOption,
            shopifyProduct = addedShopifyProduct,
            faireProduct = faireProduct,
        )
    }

    private data class SeededSkuMatch(
        val faireProductOption: ProductOption,
        val shopifyProduct: ShopifyProduct,
        val faireProduct: Product,
    )
}

package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherTask
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class RunSkuMatcherActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `endpoint throws if automatic sku-matching is not enabled`() {
        brandsPosTester.toggleAutomaticSkuMatching(false)

        assertThatThrownBy { brandsPosTester.directlyCallRunSkuMatcherAction() }
            .isBadRequestContaining("Must enable automatic SKU-matching to manually trigger SKU-matcher")
    }

    @Test
    fun `calling automatic match action creates matches by sku`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleAutomaticSkuMatching(false)

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProductOption.brandCode,
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isNull()
                assertThat(match_status).isEqualTo(MatchStatus.UNMATCHED)
            }
        }

        val brandLinkId = brandsPosTester.getBrandLinkId()
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.enableAutomaticProductMatching()
        }
        brandsPosTester.directlyCallRunSkuMatcherAction()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyProduct.variants.single().id.toString())
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            }
        }
    }

    @Test
    fun `calling automatic match action creates matches by sku if a previous match was removed`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleAutomaticSkuMatching(false)

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        val shopifyProductWithSameSKU = shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProductOption.brandCode,
                    ),
                ),
            ),
        )
        val anotherShopifyProduct = shopifyClient.addProduct()

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProductOption.token!!.toToken(),
            externalOptionId = anotherShopifyProduct.variants.single().id.toString(),
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(anotherShopifyProduct.variants.single().id.toString())
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            }
        }

        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.unlistProduct(anotherShopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()
        shopifyWebhookService.toggleWebhooks(false)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandProductOptionMatch = session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!
            assertThat(dbBrandProductOptionMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }

        val brandLinkId = brandsPosTester.getBrandLinkId()
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.enableAutomaticProductMatching()
        }
        brandsPosTester.directlyCallRunSkuMatcherAction()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(shopifyProductWithSameSKU.variants.single().id.toString())
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            }
        }
    }

    @Test
    fun `matching options pushes inventory counts to Faire`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.toggleAutomaticProductMatching(false)

        optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester) { shopifyProduct ->
            val location = shopifyClient.addLocation("default")
            shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants.single().inventoryItemId!!,
                available = 100L,
                locationId = location.id!!,
            )
            clock.advance(1, TimeUnit.DAYS)
            brandsPosTester.runShopifyProductPullTasks()
            taskRunner.runTask<ShopifyInventoryLevelPullerTask>()

            assertThat(getInventoryLevel(shopifyProduct.variants.single().id!!)).isEqualTo(100)

            taskRunner.runTask<FaireBrandInventoryPusherTask>()

            assertThat(brandFaireInternalClient.getAllAvailableInventoryCounts(brandsPosTester.brandToken)).isEmpty()
            assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()
        }

        brandsPosTester.toggleAutomaticProductMatching(true)

        val syncedProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(syncedProduct.options.single().availableQuantity).isEqualTo(100L)
    }

    private fun getInventoryLevel(externalVariantId: Long): Long? {
        return transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            InventoryCountQueries.getTotalQuantityByProductOptionExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = externalVariantId.toString(),
            )
        }
    }
}

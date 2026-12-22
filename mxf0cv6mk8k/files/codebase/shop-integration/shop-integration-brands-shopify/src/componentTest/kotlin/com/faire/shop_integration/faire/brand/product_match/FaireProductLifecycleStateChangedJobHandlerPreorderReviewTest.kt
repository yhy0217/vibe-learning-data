package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.SellingPlanMatchHandling
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSellingPlanSeeder
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireProductLifecycleStateChangedJobHandlerPreorderReviewTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var preorderSellingPlanSeeder: PreorderSellingPlanSeeder

    @Inject
    private lateinit var handler: FaireProductLifecycleStateChangedJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var faireInternalProduct: InternalProduct
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801, true)
        setupDraftProductInSellingPlan()
    }

    @Test
    fun `skips publishing while preorder sync holds selling-plan-only preorders for brand review`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        seedPreorderSyncSetting(SellingPlanMatchHandling.FLAG_FOR_REVIEW)

        val jobRun = handler.handle(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(
            "Faire product [${faireInternalProduct.token!!.toToken<PRODUCT>()}] has preorder options held for brand review, skipping.",
        )
    }

    @Test
    fun `publishes when the brand converts selling-plan-only matches to preorders`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        seedPreorderSyncSetting(SellingPlanMatchHandling.CONVERT_TO_PREORDER)

        val jobRun = handler.handle(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `publishes when preorder sync is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        seedPreorderSyncSetting(SellingPlanMatchHandling.FLAG_FOR_REVIEW)

        val jobRun = handler.handle(buildJob())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    private fun setupDraftProductInSellingPlan() {
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = DRAFT) }
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = PUBLISHED) }

        faireInternalProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findActiveIdsToImportByPosLink(session, brandsPosTester.posLinkId!!).single()
        }
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            preorderSellingPlanSeeder.seed(
                session = session,
                dbPosLink = dbPosProduct.pos_link,
                dbPosOptions = dbPosProduct.options,
            )
        }
    }

    private fun seedPreorderSyncSetting(sellingPlanMatchHandling: SellingPlanMatchHandling) {
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandsPosTester.getBrandLinkId()),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(PreorderSignalSource.PREORDER_APP to listOf()),
                sellingPlanMatchHandling = sellingPlanMatchHandling,
            )
        }
    }

    private fun buildJob(): FaireProductLifecycleStateChangedJob {
        return FaireProductLifecycleStateChangedJob(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductId = posProductId,
            shopifyProductStatusChange = ShopifyProduct.Status.active,
        )
    }
}

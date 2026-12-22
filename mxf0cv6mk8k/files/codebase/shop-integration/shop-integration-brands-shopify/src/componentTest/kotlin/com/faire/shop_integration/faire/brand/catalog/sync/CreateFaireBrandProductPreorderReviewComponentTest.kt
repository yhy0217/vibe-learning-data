package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncClassifiedProductOptionQueries
import com.faire.shop_integration.link.brand.preorder_sync.SellingPlanMatchHandling
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSellingPlanSeeder
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
import java.time.Instant

private const val PRODUCT_TITLE = "Linen Shirt With A Preorder Selling Plan"
private const val DEFAULT_SHIP_WINDOW_START_DAYS = 30

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class CreateFaireBrandProductPreorderReviewComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var createFaireBrandProductJobHandler: CreateFaireBrandProductJobHandler

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var preorderSellingPlanSeeder: PreorderSellingPlanSeeder

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
    }

    @Test
    fun `creates a flagged selling-plan-only preorder with a ship date as a draft despite importing as published`() {
        val posProductId = createProductWithPreorderSellingPlan()

        val jobRun = runCreateProductJob(posProductId)

        assertThat(jobRun.state).withFailMessage(jobRun.message).isEqualTo(RunState.DONE)
        with(brandFaireInternalClient.getProductCreationRequests().single().product!!) {
            assertThat(lifecycleState).isEqualTo(LifecycleState.DRAFT)
            assertThat(options).allSatisfy { option -> assertThat(option.expectedShipDate).isNotNull() }
        }
        val createdOptionTokens = brandFaireInternalClient.getAllProductOptionTokens(brandsPosTester.brandToken)
        assertThat(findClassifiedOptions(createdOptionTokens)).isNotEmpty().allSatisfy { dbClassifiedOption ->
            assertThat(dbClassifiedOption.isDetectedPreorder).isTrue()
            assertThat(dbClassifiedOption.appliedToFaireProductAt).isNotNull()
        }
    }

    private fun createProductWithPreorderSellingPlan(): Id<DbPosProduct> {
        val baseProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 1)
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(baseProduct.copy(status = ShopifyProduct.Status.active, title = PRODUCT_TITLE))
        }
        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED)
        }
        return transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(PreorderSignalSource.PREORDER_APP to listOf()),
                missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
                defaultShipWindowStartDaysAfterBecomingPreorder = DEFAULT_SHIP_WINDOW_START_DAYS,
                orderDeadline = PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
                sellingPlanMatchHandling = SellingPlanMatchHandling.FLAG_FOR_REVIEW,
            )
            val dbPosProduct = session.withoutIndexChecking {
                session.createYawnCriteria(DbPosProductTable) { posProducts ->
                    addEq(posProducts.name, PRODUCT_TITLE)
                }.uniqueResult()!!
            }
            preorderSellingPlanSeeder.seed(session, dbPosProduct.pos_link, dbPosProduct.options)
            dbPosProduct.id
        }
    }

    private fun runCreateProductJob(posProductId: Id<DbPosProduct>): JobRun = createFaireBrandProductJobHandler.handle(
        CreateFaireBrandProductJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = null,
        ),
    )

    private fun findClassifiedOptions(optionTokens: List<Token<PRODUCT_OPTION>>): List<ClassifiedOption> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByFaireProductOptionTokens(session, optionTokens)
                .map { dbClassifiedOption ->
                    ClassifiedOption(
                        isDetectedPreorder = dbClassifiedOption.isDetectedPreorder,
                        appliedToFaireProductAt = dbClassifiedOption.appliedToFaireProductAt,
                    )
                }
        }
    }

    private data class ClassifiedOption(val isDetectedPreorder: Boolean, val appliedToFaireProductAt: Instant?)
}

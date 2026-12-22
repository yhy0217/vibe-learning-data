package com.faire.shop_integration.faire.brand.sync.out_of_stock_policy

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyInventoryPolicyResolver.REST_INVENTORY_POLICY_CONTINUE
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

private const val FIRST_SHOPIFY_PRODUCT_ID = 123L
private const val SECOND_SHOPIFY_PRODUCT_ID = 456L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class FaireProductPushAllOutOfStockPoliciesJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: FaireProductPushAllOutOfStockPoliciesJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        addShopifyProduct(FIRST_SHOPIFY_PRODUCT_ID)
        addShopifyProduct(SECOND_SHOPIFY_PRODUCT_ID)
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()
        jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()
    }

    @Test
    fun `pushes the stored policy of every matched product`() {
        handleJob()

        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .filter { it.product?.updateMask?.paths?.contains("allowSalesWhenOutOfStock") == true }
        assertThat(requests).hasSize(2)
        assertThat(requests.map { it.product!!.allowSalesWhenOutOfStock }).containsOnly(true)
    }

    @Test
    fun `skips products with a variant whose policy was never pulled`() {
        clearStoredPolicy(SECOND_SHOPIFY_PRODUCT_ID)
        jobPublisher.runJobs(false)

        handleJob()

        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>().map { it.posProductId })
            .containsExactly(getPosProductId(FIRST_SHOPIFY_PRODUCT_ID))
    }

    @Test
    fun `skips when the brand has not opted in`() {
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }
        jobPublisher.runJobs(false)

        val jobRun = handleJob()
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand has not opted in to out-of-stock policy sync.")
        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).isEmpty()
    }

    @Test
    fun `skips when the rollout flag is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)
        jobPublisher.runJobs(false)

        val jobRun = handleJob()
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918 is off for this brand.")
        assertThat(jobPublisher.takePublishedJobs<FaireProductOutOfStockPolicyChangedJob>()).isEmpty()
    }

    private fun handleJob() = handler.handle(FaireProductPushAllOutOfStockPoliciesJob(brandsPosTester.brandLinkToken!!))

    private fun addShopifyProduct(shopifyProductId: Long): ShopifyProduct {
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(
            id = shopifyProductId,
            variantUpdatedAt = clock.currentInstant().toString(),
        )
        return shopifyClient.addProduct(
            shopifyProduct.copy(
                variants = shopifyProduct.variants.map { it.copy(inventoryPolicy = REST_INVENTORY_POLICY_CONTINUE) },
            ),
            enrich = true,
        )
    }

    private fun clearStoredPolicy(shopifyProductId: Long) {
        transactor.callPrimary { session ->
            PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalIds = setOf(shopifyProductId.toString()),
            ).single().undeletedOptions.forEach { it.sellsWhenOutOfStock = null }
        }
    }

    private fun getPosProductId(shopifyProductId: Long): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findIdByExternalIdOrNull(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProductId.toString(),
            )!!
        }
    }
}

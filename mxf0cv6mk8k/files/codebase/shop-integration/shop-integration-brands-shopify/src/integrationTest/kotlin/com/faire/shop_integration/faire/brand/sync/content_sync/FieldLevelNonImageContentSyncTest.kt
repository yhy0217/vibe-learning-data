package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.UpdateProduct
import com.graphql.client.shopify.generated.inputs.ProductInput
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests that verify the [BrandProductContentSyncEventListener] only publishes a content sync job
 * when a *relevant and enabled* text field changes, at the granularity of an individual field.
 * Field-level sync output (which fields end up in the update mask) is covered by
 * [FieldLevelNonImageContentSyncComponentTest].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FieldLevelNonImageContentSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `listener does not publish content sync job when a text field changes and sync is enabled only for other text fields`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandsPosTester.posMerchantId)
        }

        brandsPosTester.enableContentSyncFields(pushNames = true)

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        updateProductDescription(shopifyProduct.id)

        assertThat(jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()).isEmpty()
    }

    @Test
    fun `listener publishes content sync job when an enabled text field changes`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandsPosTester.posMerchantId)
        }

        brandsPosTester.enableContentSyncFields(pushNames = true)

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        updateProductTitle(shopifyProduct.id)

        assertThat(jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()).hasSize(1)
    }

    private fun updateProductTitle(shopifyProductId: String) {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.updateProduct(
                brandsPosTester.posMerchantId,
                UpdateProduct(
                    variables = UpdateProduct.Variables(
                        input = ProductInput(
                            id = shopifyProductId,
                            title = "changed title",
                        ),
                    ),
                ),
            )
        }
    }

    private fun updateProductDescription(shopifyProductId: String) {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.updateProduct(
                brandsPosTester.posMerchantId,
                UpdateProduct(
                    variables = UpdateProduct.Variables(
                        input = ProductInput(
                            id = shopifyProductId,
                            descriptionHtml = "changed description",
                        ),
                    ),
                ),
            )
        }
    }
}

package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.faire.brand.product_match.FaireProductLifecycleStateChangedJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.UpdateProduct
import com.graphql.client.shopify.generated.enums.ProductStatus
import com.graphql.client.shopify.generated.inputs.ProductInput
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class BrandProductContentSyncEventListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandPosTester: BrandsPosTester

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @BeforeEach
    fun setUp() {
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.enableContentSyncFields(pushNames = true, pushDescriptions = true)
    }

    @Test
    fun `should not publish FaireProductContentChangedJob when content sync is not enabled for brand`() {
        brandPosTester.disableContentSync()

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        updateProductTitle(shopifyProduct.id)
        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish FaireProductContentChangedJob when relevant fields did not change`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        // change irrelevant product attribute
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.updateProduct(
                brandPosTester.posMerchantId,
                UpdateProduct(
                    variables = UpdateProduct.Variables(
                        input = ProductInput(
                            id = shopifyProduct.id,
                            tags = listOf("tag1", "tag2"),
                        ),
                    ),
                ),
            )
        }

        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should not publish FaireProductContentChangedJob for shopify product that is not active`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId, status = ProductStatus.DRAFT)
        }
        updateProductTitle(shopifyProduct.id)

        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductLifecycleStateChangedJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `should publish FaireProductContentChangedJob for brand when name or description changed`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        updateProductTitle(shopifyProduct.id)
        val publishedTitleChangedJobs = jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()
        assertThat(publishedTitleChangedJobs).hasSize(1)

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        updateProductDescription(shopifyProduct.id)
        val publishedDescriptionChangedJobs = jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()
        assertThat(publishedDescriptionChangedJobs).hasSize(1)
    }

    @Test
    fun `should handle product with multiple variants correctly`() {
        val shopifyProductWithVariants = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createProductWithVariants(
                merchantId = brandPosTester.posMerchantId,
                options = mapOf("option1" to listOf("value1"), "option2" to listOf("value2"), "option3" to listOf("value3")),
            )
        }

        jobPublisher.clearJobs<FaireProductContentChangedJob>()

        updateProductTitle(shopifyProductWithVariants.id)

        val publishedJobs = jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()
        assertThat(publishedJobs).hasSize(1)
    }

    private fun updateProductTitle(shopifyProductId: String) {
        // change product name in shopify
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.updateProduct(
                brandPosTester.posMerchantId,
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
        // change product name in shopify
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.updateProduct(
                brandPosTester.posMerchantId,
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

package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.product_match.TriggerBrandProductMatchingJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class FaireBrandProductOptionSkuChangedEntityListenerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester().brandToken
        jobPublisher.clearJobs<TriggerBrandProductMatchingJob>()
    }

    @Test
    fun `changed SKU publishes TriggerBrandProductMatchingJob with the brand token`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            brandCode = "OLD-SKU",
        )
        jobPublisher.clearJobs<TriggerBrandProductMatchingJob>()

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(brandCode = "NEW-SKU")
        }

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandProductMatchingJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `unchanged SKU does not publish a job`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            brandCode = "SAME-SKU",
        )
        jobPublisher.clearJobs<TriggerBrandProductMatchingJob>()

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(name = "Updated Name")
        }

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandProductMatchingJob>()).isEmpty()
    }

    @Test
    fun `inserted option with non-null SKU publishes TriggerBrandProductMatchingJob`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            brandCode = "NEW-OPTION-SKU",
        )

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandProductMatchingJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `inserted option with null SKU does not publish a job`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            brandCode = null,
        )

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandProductMatchingJob>()).isEmpty()
    }

    @Test
    fun `job is published regardless of automaticProductMatching (handler skips matching)`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            brandCode = "INITIAL-SKU",
        )
        jobPublisher.clearJobs<TriggerBrandProductMatchingJob>()

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            dbBrandLink.disableAutomaticProductMatching()
            session.update(dbBrandLink)
        }

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(brandCode = "UPDATED-SKU")
        }

        val publishedJobs = jobPublisher.takePublishedJobs<TriggerBrandProductMatchingJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandToken).isEqualTo(brandToken)
    }
}

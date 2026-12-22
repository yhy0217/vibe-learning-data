package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.RetryBrandCatalogImportRequest
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RetryBrandCatalogImportActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandCatalogImportTestHelper: BrandCatalogImportTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        // turn off job running in these tests after linking so we can manually manipulate the job's state
        jobPublisher.runJobs(false)
    }

    @Test
    fun `throws error on empty token`() {
        assertThatThrownBy {
            brandsPosTester.directlyCallRetryBrandCatalogImportAction(RetryBrandCatalogImportRequest())
        }.isBadRequestContaining("token must be specified")
    }

    @Test
    fun `retries CANCELLED import`() {
        val createdImport = brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )

        val cancelledImport = brandsPosTester.cancelBrandCatalogImport(createdImport.token!!.toToken())
        with(cancelledImport) {
            assertThat(state).isEqualTo(BrandCatalogImport.BrandCatalogImportState.CANCELLED)
        }

        val retryImport = brandsPosTester.retryBrandCatalogImport(createdImport.token!!.toToken())
        with(retryImport) {
            assertThat(state).isEqualTo(BrandCatalogImport.BrandCatalogImportState.RETRY)
        }
    }

    @Test
    fun `retries FAILED import`() {
        val createdImport = brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )

        brandCatalogImportTestHelper.advanceBrandCatalogImportTo(
            createdImport.token!!.toToken(),
            BrandCatalogImport.BrandCatalogImportState.FAILED,
            brandsPosTester.getBrandLinkId(),
        )

        val retryImport = brandsPosTester.retryBrandCatalogImport(createdImport.token!!.toToken())
        with(retryImport) {
            assertThat(state).isEqualTo(BrandCatalogImport.BrandCatalogImportState.RETRY)
        }
    }

    @Test
    fun `throws error on invalid state transition`() {
        val createdImport = brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("haha", "hihi"),
            ),
        )

        brandCatalogImportTestHelper.advanceBrandCatalogImportTo(
            createdImport.token!!.toToken(),
            BrandCatalogImport.BrandCatalogImportState.SUCCEEDED,
            brandsPosTester.getBrandLinkId(),
        )

        assertThatThrownBy {
            brandsPosTester.retryBrandCatalogImport(createdImport.token!!.toToken())
        }.isBadRequestContaining("Can not retry import in state SUCCEEDED")
    }
}

package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FaireProductPushAllContentJobScopedTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireProductPushAllContentJobHandler: FaireProductPushAllContentJobHandler

    @Inject
    private lateinit var faireProductContentChangedJobHandler: FaireProductContentChangedJobHandler

    @Inject
    private lateinit var faireProductScopedContentChangedJobHandler: FaireProductScopedContentChangedJobHandler

    @Inject
    private lateinit var faireProductImagesChangedJobHandler: FaireProductImagesChangedJobHandler

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester =
            shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandsPosTester.enableAllContentSyncFields()
    }

    @Test
    fun `backfill scoped to newly-enabled name pushes only name and does not re-push images`() {
        brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        jobPublisher.clearContentSyncJobs()
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)

        faireProductPushAllContentJobHandler.handle(
            FaireProductPushAllContentJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                fields = setOf(ContentSyncField.NAME),
            ),
        )

        val contentJobs = jobPublisher.takePublishedJobs<FaireProductScopedContentChangedJob>()
        val imageJobs = jobPublisher.takePublishedJobs<FaireProductScopedImagesChangedJob>()

        // The image lane is not re-pushed because IMAGES is not newly enabled.
        assertThat(imageJobs).isEmpty()
        assertThat(contentJobs).hasSize(1)
        assertThat(contentJobs.single().fields).isEqualTo(setOf(ContentSyncField.NAME))

        val jobRun = faireProductScopedContentChangedJobHandler.handle(contentJobs.single())
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product!!.updateMask!!.paths).containsExactly("name")
        assertThat(updateRequest.product!!.options).isEmpty()
    }

    @Test
    fun `field disabled after backfill is scheduled is dropped from the effective mask`() {
        brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(
            FaireProductPushAllContentJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                fields = setOf(ContentSyncField.NAME, ContentSyncField.DESCRIPTION),
            ),
        )

        val contentJobs = jobPublisher.takePublishedJobs<FaireProductScopedContentChangedJob>()
        assertThat(contentJobs).hasSize(1)

        // Disable name after the backfill job is scheduled but before the child job runs.
        brandsPosTester.enableContentSyncFields(
            pushDescriptions = true,
            pushImages = true,
            pushSku = true,
            pushUpc = true,
            pushHarmonizedSystemCode = true,
            pushWeight = true,
            pushCountryOfOrigin = true,
        )
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)

        val jobRun = faireProductScopedContentChangedJobHandler.handle(contentJobs.single())
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product!!.updateMask!!.paths).containsExactly("description")
    }

    private fun takeLastUpdateProductRequest(): UpdateProductRequest {
        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(requests).isNotEmpty()
        return requests.last()
    }
}

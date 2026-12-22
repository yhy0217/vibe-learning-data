package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

/**
 * Tests that verify field-level image content sync controls work correctly.
 * This ensures that only enabled image fields are synced when image changes occur.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FieldLevelImageContentSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireProductImagesChangedJobHandler: FaireProductImagesChangedJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var posProductId: Id<DbPosProduct>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken

        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        // Create product on Faire via CreateFaireBrandProductJobHandler
        brandsPosTester.runShopifyProductPullTasks()

        val faireInternalProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        productToken = faireInternalProducts.single().token!!.toToken()
        posProductId = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!.id
        }
    }

    @Test
    fun `skip job when pushAllImages is true and image sync is disabled`() {
        setImageSync(pushImages = false)

        val changeSet = MutableChangeSet()
        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet, pushAllImages = true))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand does not have product image sync enabled.")
    }

    @Test
    fun `skip job when pushImages is false and image sync is disabled`() {
        setImageSync(pushImages = false)

        val changeSet = MutableChangeSet()
        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand does not have product image sync enabled.")
    }

    @Test
    fun `skip job when sync images is enabled but images do not change`() {
        setImageSync(pushImages = true)

        val changeSet = MutableChangeSet()
        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("No product image changes detected.")
    }

    @Test
    fun `skip job when image sync is disabled but product level images change`() {
        setImageSync(pushImages = false)

        // Create changeSet for product images
        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::imagesV2,
                oldValue = "old_images",
                newValue = "new_images",
            )
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand does not have product image sync enabled.")
    }

    @Test
    fun `skip job when image sync is disabled but option images are changed`() {
        setImageSync(pushImages = false)

        // Create changeSet for option images
        val optionChangeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProductOption::imagesV2,
                oldValue = "old_images",
                newValue = "new_images",
            )
        }
        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                    updated = mapOf(getFirstOptionId() to optionChangeSet),
                ),
            )
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand does not have product image sync enabled.")
    }

    @Test
    fun `sync only product level images when enabled and changes`() {
        setImageSync(pushImages = true)

        // Create changeSet for product images
        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::imagesV2,
                oldValue = "old_images",
                newValue = "new_images",
            )
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify only product images were updated
        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product!!.updateMask!!.paths).containsExactly("images")
    }

    @Test
    fun `sync only option images when enabled and changes`() {
        setImageSync(pushImages = true)

        // Create changeSet for option images
        val optionChangeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProductOption::imagesV2,
                oldValue = "old_images",
                newValue = "new_images",
            )
        }
        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                    updated = mapOf(getFirstOptionId() to optionChangeSet),
                ),
            )
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify only option images were updated
        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product!!.updateMask!!.paths).containsExactly("options")
        assertThat(updateRequest.product!!.options).hasSize(1)
        assertThat(updateRequest.product!!.options.single().updateMask!!.paths).containsExactly("images")
    }

    @Test
    fun `sync all images when pushAllImages is true regardless of changeSet`() {
        setImageSync(pushImages = true)

        // Empty changeSet but pushAllImages = true
        val changeSet = MutableChangeSet()
        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet, pushAllImages = true))
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify that images were updated
        val updateRequest = takeLastUpdateProductRequest()
        val productUpdateMaskPaths = updateRequest.product!!.updateMask!!.paths
        assertThat(productUpdateMaskPaths).containsExactlyInAnyOrder("images", "options")
        assertThat(updateRequest.product!!.options).isNotEmpty()
        assertThat(updateRequest.product!!.options.single().updateMask!!.paths).containsExactly("images")
    }

    @Test
    fun `sync both product and option images when both change`() {
        setImageSync(pushImages = true)

        // Create changeSet for both product and option images
        val optionChangeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProductOption::imagesV2,
                oldValue = "old_option_images",
                newValue = "new_option_images",
            )
        }

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::imagesV2,
                oldValue = "old_product_images",
                newValue = "new_product_images",
            )
            this += PropertyChange.Collection(
                DbPosProduct::options,
                MutableCollectionChangeSet.create<Id<DbPosProductOption>>(
                    updated = mapOf(getFirstOptionId() to optionChangeSet),
                ),
            )
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(buildImageJob(changeSet))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify both product and option images were updated
        val updateRequest = takeLastUpdateProductRequest()
        val productUpdateMaskPaths = updateRequest.product!!.updateMask!!.paths
        assertThat(productUpdateMaskPaths).containsExactlyInAnyOrder("images", "options")
        assertThat(updateRequest.product!!.options).hasSize(1)
        assertThat(updateRequest.product!!.options.single().updateMask!!.paths).containsExactly("images")
    }

    private fun takeLastUpdateProductRequest(): UpdateProductRequest {
        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(requests).isNotEmpty()
        return requests.last()
    }

    private fun buildImageJob(
        changeSet: MutableChangeSet,
        pushAllImages: Boolean = false,
    ): FaireProductImagesChangedJob {
        return FaireProductImagesChangedJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = changeSet,
            pushAllImages = pushAllImages,
        )
    }

    private fun getFirstOptionId(): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            dbPosProduct.options.first().id
        }
    }

    private fun setImageSync(
        pushImages: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!

            // First disable all fields
            dbBrandLink.disableContentSync()

            // Then enable requested fields
            if (pushImages) {
                val now = clock.currentInstant()
                dbBrandLink.enablePushImages(now)
                dbBrandLink.enableContentSyncMaster(now)
            }
            session.update(dbBrandLink)
        }
    }
}

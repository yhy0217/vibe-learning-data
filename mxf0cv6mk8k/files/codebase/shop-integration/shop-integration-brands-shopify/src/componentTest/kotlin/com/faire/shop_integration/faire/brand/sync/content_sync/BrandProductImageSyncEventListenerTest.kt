package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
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

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class BrandProductImageSyncEventListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandProductImageSyncEventListener: BrandProductImageSyncEventListener

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.enableContentSyncFields(pushImages = true)
    }

    @Test
    fun `does not publish when content sync is disabled for the brand`() {
        val posProductId = seedProduct(productId = 1)
        brandsPosTester.disableContentSync()

        onPosProductUpdated(posProductId, productImagesChangeSet())

        assertNoJobPublished()
    }

    @Test
    fun `does not publish when pushImages is disabled for the brand`() {
        val posProductId = seedProduct(productId = 2)
        brandsPosTester.enableContentSyncFields(pushNames = true)

        onPosProductUpdated(posProductId, productImagesChangeSet())

        assertNoJobPublished()
    }

    @Test
    fun `does not publish when no relevant field changed`() {
        val posProductId = seedProduct(productId = 3)

        onPosProductUpdated(posProductId, irrelevantFieldChangeSet())

        assertNoJobPublished()
    }

    @Test
    fun `does not publish for a product that is not active`() {
        val posProductId = seedProduct(productId = 4, status = ShopifyProduct.Status.draft)

        onPosProductUpdated(posProductId, productImagesChangeSet())

        assertNoJobPublished()
    }

    @Test
    fun `publishes when product-level images change`() {
        val posProductId = seedProduct(productId = 5)

        onPosProductUpdated(posProductId, productImagesChangeSet())

        val job = jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>().single()
        assertThat(job.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
        assertThat(job.posProductId).isEqualTo(posProductId)
        assertThat(job.pushAllImages).isFalse()
    }

    @Test
    fun `publishes when an option-level image changes`() {
        val posProductId = seedProduct(productId = 6)
        val optionId = 100L.toId<DbPosProductOption>()

        onPosProductUpdated(posProductId, optionImagesChangeSet(listOf(optionId)))

        assertThat(jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()).hasSize(1)
    }

    @Test
    fun `publishes exactly one job when multiple options have image changes`() {
        val posProductId = seedProduct(productId = 7)
        val optionIds = listOf(
            101L.toId<DbPosProductOption>(),
            102L.toId<DbPosProductOption>(),
            103L.toId<DbPosProductOption>(),
        )

        onPosProductUpdated(posProductId, optionImagesChangeSet(optionIds))

        assertThat(jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()).hasSize(1)
    }

    private fun onPosProductUpdated(posProductId: Id<DbPosProduct>, changeSet: ChangeSet) {
        brandProductImageSyncEventListener.onPosProductUpdated(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductId = posProductId,
            posProductChangeSet = changeSet,
        )
    }

    private fun assertNoJobPublished() {
        assertThat(jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()).isEmpty()
    }

    private fun seedProduct(
        productId: Long,
        status: ShopifyProduct.Status = ShopifyProduct.Status.active,
    ): Id<DbPosProduct> {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = productId, status = status))
        brandsPosTester.runShopifyProductPullTasks()
        jobPublisher.clearJobs<FaireProductImagesChangedJob>()

        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!.id
        }
    }

    // Mirrors how ShopifyPosEntityUpdater represents image changes in production: imagesV2 is a
    // collection property, so an image add/remove/reorder is a PropertyChange.Collection, not a Scalar.
    private fun productImagesChangeSet(): ChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        collectionChangeSet.trackAddedItem(Id.generate())
        return collectionChangeSet.toChangeSet(DbPosProduct::imagesV2)
    }

    private fun irrelevantFieldChangeSet(): ChangeSet {
        val changeSet = MutableChangeSet()
        changeSet += PropertyChange.Scalar(
            property = DbPosProduct::name,
            oldValue = "Old Name",
            newValue = "New Name",
        )
        return changeSet
    }

    private fun optionImagesChangeSet(optionIds: List<Id<DbPosProductOption>>): ChangeSet {
        val collectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
        for (optionId in optionIds) {
            val optionChangeSet = MutableChangeSet()
            optionChangeSet += PropertyChange.Collection(
                DbPosProductOption::imagesV2,
                MutableCollectionChangeSet.create<Id<DbPosImageV2>>().apply { trackAddedItem(Id.generate()) },
            )
            collectionChangeSet.trackUpdatedItem(optionId, optionChangeSet)
        }
        return collectionChangeSet.toChangeSet(DbPosProduct::options)
    }
}

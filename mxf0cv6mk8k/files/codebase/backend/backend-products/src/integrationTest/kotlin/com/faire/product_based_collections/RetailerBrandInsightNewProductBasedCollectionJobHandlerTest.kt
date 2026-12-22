package com.faire.product_based_collections

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.BackendProductImageSelector.selectProductImage
import com.faire.product.ProductBuilder
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.proto.data.UserMilestone
import com.faire.proto.retailer.RetailerBrandInsight
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PRODUCT_BASED_COLLECTION
import com.faire.retailers.insights.DbRetailerBrandInsightTable
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.setBrandMilestone
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.APPAREL_COLLECTIONS)
@ShareInjectorByFingerprint
internal class RetailerBrandInsightNewProductBasedCollectionJobHandlerTest {

    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var testProduct: Product
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var testBrand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var productBasedCollection: ProductBasedCollection

    @Before
    fun setup() {
        testBrand = brandBuilderProvider.get()
            .setPrimaryCategory(Brand.PrimaryCategory.WOMENS_APPAREL)
            .build()

        testProduct = productBuilderProvider.get().build(testBrand)

        retailerUser = retailerUserTesterFactory.signUp()
        brandUser = brandUserTesterFactory.signUp(brandToken = testBrand.token!!)

        productBasedCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = List(10) { productBuilderProvider.get().build(testBrand) },
                brandToken = testBrand.token!!,
                thumbnailImage = brandUser.uploadImage(),
            ),
        )
    }

    @Test
    fun `brand insights are created properly`() {
        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)
        assertThat(jobPublisher.publishedJobsCount<RetailerBrandInsightNewProductBasedCollectionJob>()).isEqualTo(1)

        assertThat(fetchCurrentRetailerBrandInsights().single().type).isEqualTo(NEW_PRODUCT_BASED_COLLECTION)
    }

    @Test
    fun `brand insights are expired properly for un-published collection`() {
        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)

        with(fetchCurrentRetailerBrandInsights().single()) {
            assertThat(type).isEqualTo(NEW_PRODUCT_BASED_COLLECTION)

            // ensure date of expiry is after current date
            assertThat(expiresAt).isEqualTo(clock.currentDateTime().plusMonths(2))
        }

        clock.advance(1, TimeUnit.DAYS)

        brandUser.updateProductBasedCollection(productBasedCollection.copy(state = ProductBasedCollectionState.ARCHIVED))

        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)
        assertThat(jobPublisher.publishedJobsCount<RetailerBrandInsightNewProductBasedCollectionJob>()).isEqualTo(2)

        // verify that the insight has expired; expiresAt = now
        assertThat(fetchCurrentRetailerBrandInsights().single().expiresAt).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `brand insights are expired properly for collection without enough products`() {
        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)

        with(fetchCurrentRetailerBrandInsights().single()) {
            assertThat(type).isEqualTo(NEW_PRODUCT_BASED_COLLECTION)

            // ensure date of expiry is after current date
            assertThat(expiresAt).isEqualTo(clock.currentDateTime().plusMonths(2))
        }

        clock.advance(1, TimeUnit.DAYS)

        val updatedItems = brandUser.updateBrandProductBasedCollectionItems(
            updateRequest = UpdateProductBasedCollectionItemRequest(
                deletedItems = productBasedCollection.items,
                createdItems = listOf(
                    ProductBasedCollectionItem(
                        product = ProductBasedCollectionItem.ProductBasedCollectionProduct(
                            productToken = testProduct.token,
                            name = testProduct.name,
                            description = testProduct.description,
                            image = selectProductImage(testProduct),
                        ),
                    ),
                ),
            ),
            productBasedCollectionToken = productBasedCollection.token!!.toToken(),
        )
        // collection is no longer eligible for insight
        assertThat(updatedItems.items).hasSize(1)

        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)
        assertThat(jobPublisher.publishedJobsCount<RetailerBrandInsightNewProductBasedCollectionJob>()).isEqualTo(2)

        // verify that the insight has expired; expiresAt = now
        assertThat(fetchCurrentRetailerBrandInsights().single().expiresAt).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `draft collection has insight created only when published within 2 months of creation`() {
        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)
        assertThat(fetchCurrentRetailerBrandInsights().single().type).isEqualTo(NEW_PRODUCT_BASED_COLLECTION)

        val productBasedCollectionDraftToCreateInsight = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = List(10) { productBuilderProvider.get().build(testBrand) },
                brandToken = testBrand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                state = ProductBasedCollectionState.DRAFT,
            ),
        )

        val productBasedCollectionDraft = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = List(10) { productBuilderProvider.get().build(testBrand) },
                brandToken = testBrand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                state = ProductBasedCollectionState.DRAFT,
            ),
        )

        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)

        // Insights not created for draft products
        assertThat(fetchCurrentRetailerBrandInsights().single().type).isEqualTo(NEW_PRODUCT_BASED_COLLECTION)
        assertThat(jobPublisher.publishedJobsCount<RetailerBrandInsightNewProductBasedCollectionJob>()).isEqualTo(3)

        brandUser.updateProductBasedCollection(
            productBasedCollectionDraftToCreateInsight.copy(state = ProductBasedCollectionState.PUBLISHED),
        )

        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)
        assertThat(jobPublisher.publishedJobsCount<RetailerBrandInsightNewProductBasedCollectionJob>()).isEqualTo(4)
        with(fetchCurrentRetailerBrandInsights()) {
            assertThat(this).hasSize(2)
            assertThat(this).allMatch { it.type == NEW_PRODUCT_BASED_COLLECTION }
        }

        clock.advance(70, TimeUnit.DAYS)
        brandUser.updateProductBasedCollection(
            productBasedCollectionDraft.copy(state = ProductBasedCollectionState.PUBLISHED),
        )

        jobPublisher.processJobsOfType(RetailerBrandInsightNewProductBasedCollectionJob::class.java)
        assertThat(jobPublisher.publishedJobsCount<RetailerBrandInsightNewProductBasedCollectionJob>()).isEqualTo(5)
        // collection is too stale to have an insight created
        with(fetchCurrentRetailerBrandInsights()) {
            assertThat(this).hasSize(2)
            assertThat(this).allMatch { it.type == NEW_PRODUCT_BASED_COLLECTION }
        }
    }

    @Test
    @RunJobs
    fun `insights are created correctly when called in service`() {
        assertThat(fetchCurrentRetailerBrandInsights()).hasSize(1) // created from setup

        val apparelBrand = brandBuilderProvider.get()
            .setPrimaryCategory(Brand.PrimaryCategory.WOMENS_APPAREL)
            .build()
        val apparelBrandUser = brandUserTesterFactory.signUp(apparelBrand.token!!)

        val extensionBrand = brandBuilderProvider.get().build()
        val extensionBrandUser = brandUserTesterFactory.signUp(extensionBrand.token!!)

        val nonApparelBrandWithMilestone = brandBuilderProvider.get().build()
        val nonApparelBrandUserWithMilestone = brandUserTesterFactory.signUp(nonApparelBrandWithMilestone.token!!)
        nonApparelBrandUserWithMilestone.setBrandMilestone(UserMilestone.BrandMilestone.HAS_SEEN_PRODUCT_BASED_COLLECTIONS)

        val apparelProductBasedCollection = apparelBrandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = List(10) { productBuilderProvider.get().build(apparelBrand) },
                brandToken = apparelBrand.token!!,
                thumbnailImage = apparelBrandUser.uploadImage(),
            ),
        )
        assertThat(fetchCurrentRetailerBrandInsights()).hasSize(2)

        extensionBrandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = List(10) { productBuilderProvider.get().build(extensionBrand) },
                brandToken = extensionBrand.token!!,
                thumbnailImage = extensionBrandUser.uploadImage(),
            ),
        )

        assertThat(fetchCurrentRetailerBrandInsights()).hasSize(3)

        nonApparelBrandUserWithMilestone.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = List(10) { productBuilderProvider.get().build(nonApparelBrandWithMilestone) },
                brandToken = nonApparelBrandWithMilestone.token!!,
                thumbnailImage = nonApparelBrandUserWithMilestone.uploadImage(),
            ),
        )
        assertThat(fetchCurrentRetailerBrandInsights()).hasSize(4)

        apparelBrandUser.deleteProductBasedCollection(apparelProductBasedCollection.token!!.toToken())
        with(fetchCurrentRetailerBrandInsights()) {
            assertThat(this).hasSize(4)
            // other collections are not expired
            assertThat(filter { it.expiresAt > clock.currentDateTime() }).hasSize(3)
            // apparelProductBasedCollection insight is expired
            assertThat(singleOrNull { it.expiresAt == clock.currentDateTime() }).isNotNull()
        }
    }

    private fun fetchCurrentRetailerBrandInsights(): List<Insight> {
        return transactor.callReplicaReadOnly { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbRetailerBrandInsightTable) { insights ->
                    addLe(insights.availableAt, clock.currentDateTime())
                }.list()
            }.map { Insight(availableAt = it.availableAt, expiresAt = it.expiresAt, type = it.type) }
        }
    }

    data class Insight(
        val availableAt: DateTime,
        val expiresAt: DateTime,
        val type: RetailerBrandInsight.InsightType,
    )
}

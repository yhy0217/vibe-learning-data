package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.common.toExtendedIso8601
import com.faire.core.jobqueue.JobHandler.AbortJobException
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLinkShopifyPerformanceTrackingSetting
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyPerformanceTrackingCollectionCreateFailedMetric.Labels
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyPerformanceTrackingCollectionCreateFailedMetric.NextStep
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyPerformanceTrackingCollectionCreateFailedMetric.Reason
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollection
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollectionProductRank
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductRankQueries
import com.faire.test.RunJobs
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeCollectionsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.enums.CollectionSortOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import com.graphql.client.shopify.generated.getcollections.Collection as GetCollectionsGraphQLCollection

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class CreateOrDeleteShopifyCollectionForPerformanceTrackingJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var createOrDeleteShopifyCollectionForPerformanceTrackingJobHandler:
        CreateOrDeleteShopifyCollectionForPerformanceTrackingJobHandler

    @Inject
    private lateinit var collectionsGraphQLClient: FakeCollectionsGraphQLClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyCollectionProductRankFactory: DbShopifyCollectionProductRank.Factory

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    @RunJobs
    fun `opting in to sharing Shopify performance data with Faire creates a collection in Shopify`() {
        enableShopifyPerformanceSharing()

        val externalId = transactor.callPrimaryReadOnly { session ->
            val dbShopifyCollectionForPerformanceTracking = getDbShopifyPerformanceTrackingSetting(session)!!
                .shopifyCollection!!
            with(dbShopifyCollectionForPerformanceTracking) {
                assertThat(title).isEqualTo("New! Shopify performance sharing is now turned on")
                assertThat(collectionType).isEqualTo(DbShopifyCollection.Companion.CollectionType.SMART)
                assertThat(sortOrder).isEqualTo(CollectionSortOrder.BEST_SELLING)
                assertThat(external_updated_at).isEqualTo(clock.currentInstant())
            }

            dbShopifyCollectionForPerformanceTracking.external_id
        }

        assertThat(shopifyClient.collections).containsExactlyEntriesOf(
            mapOf(
                externalId.toLong() to GetCollectionsGraphQLCollection(
                    id = externalId,
                    title = "New! Shopify performance sharing is now turned on",
                    updatedAt = clock.currentTimeMillis().toExtendedIso8601(),
                    sortOrder = CollectionSortOrder.BEST_SELLING,
                    handle = "for-shopify-performance-tracking",
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `opting out of sharing Shopify performance data with Faire deletes the collection in Shopify`() {
        enableShopifyPerformanceSharing()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        shareShopifyPerformanceDataWithFaire = false,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection).isNull()
        }

        assertThat(shopifyClient.collections).isEmpty()
    }

    @Test
    @RunJobs
    fun `job is skipped if the brand's preference for Shopify performance tracking has not been set`() {
        assertThatThrownBy {
            createOrDeleteShopifyCollectionForPerformanceTrackingJobHandler.handleInTokenScope(
                CreateOrDeleteShopifyCollectionForPerformanceTrackingJob(
                    identifierToken = brandsPosTester.brandLinkToken!!,
                ),
            )
        }.isInstanceOf(AbortJobException::class.java).hasMessage("DbShopifyPerformanceTrackingSetting is missing")
    }

    @Test
    @RunJobs
    fun `job is skipped if the brand wants to share their performance data with Faire and already has the collection`() {
        enableShopifyPerformanceSharing()

        val version = transactor.callPrimaryReadOnly { session ->
            getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!.version
        }

        val externalId = shopifyClient.collections.values.single().id

        assertThatThrownBy {
            runCreateOrDeleteCollectionJob()
        }.isInstanceOf(SkipJobException::class.java).hasMessage("Collection already exists")

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!.version)
                .isEqualTo(version)
        }
        assertThat(shopifyClient.collections.values.single().id).isEqualTo(externalId)
    }

    @Test
    @RunJobs
    fun `collection is recreated if brand wants to share their performance data with Faire, but has deleted the collection`() {
        enableShopifyPerformanceSharing()

        val oldExternalId = shopifyClient.collections.values.single().id

        deleteCollectionInShopify()

        // Should recreate the collection
        runCreateOrDeleteCollectionJob()
        val newExternalId = shopifyClient.collections.values.single().id
        assertThat(newExternalId).isNotEqualTo(oldExternalId)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!.external_id)
                .isEqualTo(newExternalId)
        }
    }

    @Test
    @RunJobs
    fun `recreating the collection soft-deletes the replaced collection and removes its product ranks`() {
        enableShopifyPerformanceSharing()

        val replacedCollectionId = transactor.callPrimary { session ->
            val replacedCollection = getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!
            shopifyCollectionProductRankFactory.create(
                session = session,
                shopifyProductExternalId = "gid://shopify/Product/1",
                collectionId = replacedCollection.id,
                position = 0,
            )
            replacedCollection.id
        }

        deleteCollectionInShopify()
        runCreateOrDeleteCollectionJob()

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!.id)
                .isNotEqualTo(replacedCollectionId)
            assertThat(session.get(DbShopifyCollection::class, replacedCollectionId)!!.deleted).isTrue()
            assertThat(ShopifyCollectionProductRankQueries.findByCollectionId(session, replacedCollectionId)).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `failed collection creates are counted by reason`() {
        enableShopifyPerformanceSharing()

        deleteCollectionInShopify()
        collectionsGraphQLClient.canCreateCollection = false

        assertThatThrownBy {
            runCreateOrDeleteCollectionJob()
        }.isInstanceOf(AbortJobException::class.java)

        MetricAssert.assertThatMetric(ShopifyPerformanceTrackingCollectionCreateFailedMetric)
            .withLabels(
                Labels.REASON withValue Reason.HANDLE_REJECTED,
                Labels.NEXT_STEP withValue NextStep.RETRY_WITH_GENERATED_HANDLE,
            )
            .hasCountOf(1)
        MetricAssert.assertThatMetric(ShopifyPerformanceTrackingCollectionCreateFailedMetric)
            .withLabels(
                Labels.REASON withValue Reason.HANDLE_REJECTED,
                Labels.NEXT_STEP withValue NextStep.ABORT,
            )
            .hasCountOf(1)
    }

    @Test
    @RunJobs
    fun `a recreate whose handle is still rejected after retrying clears the deleted collection reference`() {
        enableShopifyPerformanceSharing()

        deleteCollectionInShopify()
        collectionsGraphQLClient.canCreateCollection = false

        assertThatThrownBy {
            runCreateOrDeleteCollectionJob()
        }.isInstanceOf(AbortJobException::class.java)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection).isNull()
        }
    }

    @Test
    @RunJobs
    fun `a recreate that fails for a reason other than the handle keeps the deleted collection reference`() {
        enableShopifyPerformanceSharing()

        val deletedExternalId = shopifyClient.collections.values.single().id

        deleteCollectionInShopify()
        collectionsGraphQLClient.canCreateCollection = false
        collectionsGraphQLClient.createCollectionUserErrorField = "ruleSet"

        assertThatThrownBy {
            runCreateOrDeleteCollectionJob()
        }.isInstanceOf(AbortJobException::class.java)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!.external_id)
                .isEqualTo(deletedExternalId)
        }
        MetricAssert.assertThatMetric(ShopifyPerformanceTrackingCollectionCreateFailedMetric)
            .withLabels(
                Labels.REASON withValue Reason.OTHER_USER_ERROR,
                Labels.NEXT_STEP withValue NextStep.ABORT,
            )
            .hasCountOf(1)
    }

    @Test
    @RunJobs
    fun `collection is recreated under a generated handle when the fixed handle is taken but no collection has it`() {
        enableShopifyPerformanceSharing()

        deleteCollectionInShopify()
        collectionsGraphQLClient.takenHandlesWithoutVisibleCollection.add("for-shopify-performance-tracking")

        runCreateOrDeleteCollectionJob()

        val recreatedCollection = shopifyClient.collections.values.single()
        assertThat(recreatedCollection.handle).isNotEqualTo("for-shopify-performance-tracking")
        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection!!.external_id)
                .isEqualTo(recreatedCollection.id)
        }
    }

    @Test
    @RunJobs
    fun `job is skipped if the brand does not want to share their performance data with Faire and has no collection`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        shareShopifyPerformanceDataWithFaire = false,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection).isNull()
        }
        assertThat(shopifyClient.collections).isEmpty()

        assertThatThrownBy {
            createOrDeleteShopifyCollectionForPerformanceTrackingJobHandler.handleInTokenScope(
                CreateOrDeleteShopifyCollectionForPerformanceTrackingJob(
                    identifierToken = brandsPosTester.brandLinkToken!!,
                ),
            )
        }.isInstanceOf(SkipJobException::class.java).hasMessage("Collection does not exist")

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection).isNull()
        }
        assertThat(shopifyClient.collections).isEmpty()
    }

    @Test
    @RunJobs
    fun `job is aborted if the collection cannot be created`() {
        collectionsGraphQLClient.canCreateCollection = false

        enableShopifyPerformanceSharing()

        transactor.callPrimaryReadOnly { session ->
            assertThat(getDbShopifyPerformanceTrackingSetting(session)!!.shopifyCollection).isNull()
        }
        assertThat(shopifyClient.collections).isEmpty()

        assertThat(TestErrorAppender.takeEntries().single().message).isEqualTo(
            "job finished job.name=CreateOrDeleteShopifyCollectionForPerformanceTrackingJobHandler job.state=ABORTED " +
                "job.message=Failed to create Shopify collection for performance tracking: " +
                "[handle]: Handle has already been taken",
        )
    }

    private fun enableShopifyPerformanceSharing() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        shareShopifyPerformanceDataWithFaire = true,
                    ),
                ),
            ),
        )
    }

    private fun runCreateOrDeleteCollectionJob() {
        brandsPosTester.inBrandLinkScope {
            createOrDeleteShopifyCollectionForPerformanceTrackingJobHandler.handleInTokenScope(
                CreateOrDeleteShopifyCollectionForPerformanceTrackingJob(
                    identifierToken = brandsPosTester.brandLinkToken!!,
                ),
            )
        }
    }

    private fun getDbShopifyPerformanceTrackingSetting(session: ReadSession):
        DbBrandLinkShopifyPerformanceTrackingSetting? {
        val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
        return dbBrandLink.shopifyPerformanceTrackingSetting
    }

    private fun deleteCollectionInShopify() {
        val merchantDataStores = shopifyMerchantDataStores.merchantDataStores
        val collections = merchantDataStores.getValue(PosTestDefaults.MERCHANT_ID).collections
        collections.clear()
    }
}

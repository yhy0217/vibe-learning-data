package com.faire.shop_integration.syncpos.shopify.collection

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobHandler.AbortJobException
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_PAGE_SIZE
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_REQUEST_LIMIT
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.sync.shopify.CreateOrDeleteShopifyCollectionForPerformanceTrackingJob
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductsFirehoseRecorder.Companion.SHOPIFY_COLLECTION_PRODUCTS_STREAM
import com.faire.test.RunJobs
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeCollectionsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisRecord
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import com.google.inject.Module
import com.google.inject.Provider
import com.graphql.client.shopify.generated.enums.MediaStatus
import com.graphql.client.shopify.generated.enums.ProductStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.Image as GetProductsInCollectionPaginatedGraphQLImage
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.Media as GetProductsInCollectionPaginatedGraphQLMedia
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.Media2 as GetProductsInCollectionPaginatedGraphQLMedia2
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.MediaConnection as GetProductsInCollectionPaginatedGraphQLMediaConnection
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.MediaConnection2 as GetProductsInCollectionPaginatedGraphQLMediaConnection2
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.MediaImage as GetProductsInCollectionPaginatedGraphQLMediaImage
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.MediaImage2 as GetProductsInCollectionPaginatedGraphQLMediaImage2
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.Product as GetProductsInCollectionPaginatedGraphQLProduct
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.ProductVariant as GetProductsInCollectionPaginatedGraphQLProductVariant
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.ProductVariantConnection as GetProductsInCollectionPaginatedGraphQLProductVariantConnection

private const val SHOPIFY_STORE_ID = "shopify-store-id"
private const val SKU_PREFIX = "SKU-"
private const val PRODUCT_PREFIX = "Product "
private const val DESCRIPTION_PREFIX = "Description for product "
private const val IMAGE_PREFIX = "https://example.com/image/"
private const val IMAGE_SUFFIX = ".jpg"
private const val VARIANT_ID_PREFIX = "variant-id-"
private const val IMAGE_ID_PREFIX = "image-id-"
private const val DEFAULT_PUBLISH_AT_STRING = "2025-01-01T00:00:00Z"

private const val pageSize = 5
private const val fetchLimit = 10

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)
internal class ShopifyCollectionForPerformanceTrackingPullerJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var shopifyCollectionForPerformanceTrackingPullerJobHandler:
        ShopifyCollectionForPerformanceTrackingPullerJobHandler

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var collectionsGraphQLClient: FakeCollectionsGraphQLClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyCollectionProductsFirehoseRecorder: ShopifyCollectionProductsFirehoseRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_REQUEST_LIMIT, fetchLimit)
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_PAGE_SIZE, pageSize)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(SHOPIFY_STORE_ID)
            .buildBrandTester()
    }

    @Test
    fun `job is skipped when there is no collection associated with the brand`() {
        // run the job handler before creating the collection through opting in
        assertThatThrownBy { handleJob() }.isInstanceOf(JobHandler.SkipJobException::class.java).hasMessage(
            "No Shopify performance tracking setting - before fetching products",
        )
    }

    @Test
    fun `job is skipped when the brand has opted out of sharing their performance data with Faire`() {
        setSharePerformanceDataWithFaire(true)
        setSharePerformanceDataWithFaire(false)
        assertThatThrownBy { handleJob() }.isInstanceOf(JobHandler.SkipJobException::class.java).hasMessage(
            "Shopify performance is not shared with Faire - before fetching products",
        )
    }

    @Test
    @RunJobs
    fun `does not export to Firehose when consent is revoked during product fetch`() {
        setSharePerformanceDataWithFaire(true)
        setExternalProducts(listOf("1"), publishedToShopifyOnlineStore = true)
        val collectionId = getCollectionId()
        collectionsGraphQLClient.onGetProductsInCollectionPaginated = {
            transactor.callPrimary { session ->
                val setting = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
                    .shopifyPerformanceTrackingSetting!!
                setting.shareShopifyPerformanceDataWithFaire = false
                session.update(setting)
            }
        }

        assertThatThrownBy { handleJob() }.isInstanceOf(JobHandler.SkipJobException::class.java).hasMessage(
            "Shopify performance is not shared with Faire - after fetching products",
        )

        assertThat(getRankRows(collectionId)).isEmpty()
        assertThat(flushAndGetFirehoseRecords()).isEmpty()
    }

    @Test
    @RunJobs
    fun `writes rank rows to MySQL and sends records to Firehose`() {
        val size = fetchLimit - pageSize + 1
        runPerformancePullJobWithShopifyProductsSize(size)

        val collectionId = getCollectionId()
        val rankRows = getRankRows(collectionId)
        assertThat(rankRows).hasSize(size)
        for ((index, row) in rankRows.withIndex()) {
            assertThat(row.collectionId).isEqualTo(collectionId)
            assertThat(row.shopifyProductExternalId).isEqualTo((index + 1).toString())
            assertThat(row.position).isEqualTo(index)
        }

        val records = flushAndGetFirehoseRecords()
        assertThat(records).hasSize(size)
        for (i in 0 until size) {
            assertKinesisRecord(records = records, index = i, collectionIdLong = collectionId.longValue())
        }
    }

    @Test
    @RunJobs
    fun `writes up to the fetch limit to both MySQL and Firehose when collection has more products`() {
        runPerformancePullJobWithShopifyProductsSize(fetchLimit + 1)

        val rankRows = getRankRows(getCollectionId())
        assertThat(rankRows).hasSize(fetchLimit)
        assertThat(rankRows.map { it.position }).isEqualTo((0 until fetchLimit).toList())

        assertThat(flushAndGetFirehoseRecords()).hasSize(fetchLimit)
    }

    @Test
    @RunJobs
    fun `writes to both MySQL and Firehose when products fewer than page size`() {
        val size = pageSize - 1
        runPerformancePullJobWithShopifyProductsSize(size)

        assertThat(getRankRows(getCollectionId())).hasSize(size)
        assertThat(flushAndGetFirehoseRecords()).hasSize(size)
    }

    @Test
    @RunJobs
    fun `writes nothing to MySQL or Firehose when collection has zero products`() {
        runPerformancePullJobWithShopifyProductsSize(0)

        assertThat(getRankRows(getCollectionId())).isEmpty()
        assertThat(flushAndGetFirehoseRecords()).isEmpty()
    }

    @Test
    @RunJobs
    fun `sends Firehose record with published to online store as false`() {
        runPerformancePullJobWithShopifyProductsSize(1, publishedToShopifyOnlineStore = false)

        val records = flushAndGetFirehoseRecords()
        assertThat(records).hasSize(1)
        assertKinesisRecord(
            records = records,
            index = 0,
            collectionIdLong = getCollectionId().longValue(),
            publishedToShopifyOnlineStore = false,
        )
    }

    @Test
    @RunJobs
    fun `re-running the job upserts rank rows without duplicates and updates positions`() {
        val size = 3
        runPerformancePullJobWithShopifyProductsSize(size)

        val collectionId = getCollectionId()
        val firstRun = getRankRows(collectionId)
        assertThat(firstRun.map { it.shopifyProductExternalId to it.position })
            .containsExactly("1" to 0, "2" to 1, "3" to 2)

        setExternalProducts(listOf("3", "2", "1"), publishedToShopifyOnlineStore = true)
        val secondJobRun = handleJob()
        assertThat(secondJobRun.state).isEqualTo(RunState.DONE)

        val secondRun = getRankRows(collectionId)
        assertThat(secondRun).hasSize(size)
        assertThat(secondRun.map { it.shopifyProductExternalId to it.position })
            .containsExactly("3" to 0, "2" to 1, "1" to 2)
    }

    @Test
    @RunJobs
    fun `re-running the job removes rank rows for products no longer in the collection`() {
        runPerformancePullJobWithShopifyProductsSize(3)

        val collectionId = getCollectionId()
        assertThat(getRankRows(collectionId).map { it.shopifyProductExternalId })
            .containsExactly("1", "2", "3")

        setExternalProducts(listOf("2", "4"), publishedToShopifyOnlineStore = true)
        val secondJobRun = handleJob()
        assertThat(secondJobRun.state).isEqualTo(RunState.DONE)

        assertThat(getRankRows(collectionId).map { it.shopifyProductExternalId to it.position })
            .containsExactly("2" to 0, "4" to 1)
    }

    @Test
    @RunJobs
    fun `aborts job if collection does not exist and publishes job to create the collection`() {
        setSharePerformanceDataWithFaire(true)

        removeCollectionFromShopify()

        assertThatThrownBy { handleJob() }.isInstanceOf(AbortJobException::class.java).hasMessage(
            "Products not found for [collectionId=${shopifyMerchantDataStores.currentCollectId.toLong()}], published job to re-create collection.",
        )

        val publishedJob = jobPublisher.lastPublishedJob<CreateOrDeleteShopifyCollectionForPerformanceTrackingJob>()
        assertThat(publishedJob).isNotNull()
        assertThat(publishedJob.identifierToken).isEqualTo(brandsPosTester.brandLinkToken!!)
    }

    private fun runPerformancePullJobWithShopifyProductsSize(size: Int, publishedToShopifyOnlineStore: Boolean = true) {
        setSharePerformanceDataWithFaire(true)
        val externalProductIds = (1..size).map { it.toString() }
        setExternalProducts(externalProductIds, publishedToShopifyOnlineStore)

        val jobRun = handleJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    private data class RankRow(
        val shopifyProductExternalId: String,
        val collectionId: Id<DbShopifyCollection>,
        val position: Int,
    )

    private fun getRankRows(collectionId: Id<DbShopifyCollection>): List<RankRow> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbShopifyCollectionProductRankTable) { ranks ->
                addEq(ranks.collectionId, collectionId)
            }.list().map { RankRow(it.shopifyProductExternalId, it.collectionId, it.position) }
        }.sortedBy { it.position }
    }

    private fun flushAndGetFirehoseRecords(): List<KinesisRecord> {
        shopifyCollectionProductsFirehoseRecorder.flush()
        return kinesisFirehoseClient.getRecordsOrThrow(SHOPIFY_COLLECTION_PRODUCTS_STREAM)
    }

    private fun assertKinesisRecord(
        records: List<KinesisRecord>,
        index: Int,
        collectionIdLong: Long,
        publishedToShopifyOnlineStore: Boolean = true,
    ) {
        val record = records[index] as ShopifyCollectionProductsFirehoseRecorder.ShopifyCollectionProductRecord
        val idString = (index + 1).toString()

        assertThat(record.collectionId).isEqualTo(collectionIdLong)
        assertThat(record.externalId).isEqualTo(idString)
        assertThat(record.rank).isEqualTo(index)
        assertThat(record.title).isEqualTo("$PRODUCT_PREFIX$idString")
        assertThat(record.descriptionHtml).isEqualTo("$DESCRIPTION_PREFIX$idString")
        assertThat(record.status).isEqualTo(ProductStatus.ACTIVE)
        assertThat(record.publishedToSalesChannel).isTrue()
        assertThat(record.publishedToShopifyOnlineStore).isEqualTo(publishedToShopifyOnlineStore)

        val parsedProduct = createCustomGson().fromJson(
            record.productJson!!,
            GetProductsInCollectionPaginatedGraphQLProduct::class.java,
        )
        assertThat(parsedProduct.id).isEqualTo(idString)
        assertThat(parsedProduct.variants.nodes).hasSize(2)
        assertThat(parsedProduct.variants.nodes[0].sku).isEqualTo("$SKU_PREFIX$idString")
        val variantMedia = parsedProduct.variants.nodes[0].media.nodes[0] as GetProductsInCollectionPaginatedGraphQLMediaImage
        assertThat(variantMedia.id).isEqualTo("$IMAGE_ID_PREFIX$idString")

        val productMediaImage = parsedProduct.media.nodes[0] as GetProductsInCollectionPaginatedGraphQLMediaImage2
        assertThat(productMediaImage.image!!.url).isEqualTo("$IMAGE_PREFIX$idString$IMAGE_SUFFIX")
    }

    private fun createCustomGson(): Gson {
        return GsonBuilder()
            .registerTypeAdapter(
                GetProductsInCollectionPaginatedGraphQLMedia::class.java,
                JsonDeserializer<GetProductsInCollectionPaginatedGraphQLMedia> { json, _, context ->
                    context.deserialize(json, GetProductsInCollectionPaginatedGraphQLMediaImage::class.java)
                },
            )
            .registerTypeAdapter(
                GetProductsInCollectionPaginatedGraphQLMedia2::class.java,
                JsonDeserializer<GetProductsInCollectionPaginatedGraphQLMedia2> { json, _, context ->
                    context.deserialize(json, GetProductsInCollectionPaginatedGraphQLMediaImage2::class.java)
                },
            )
            .create()
    }

    private fun handleJob(): JobRun {
        return brandLinkScoping.inTokenScopedContext(brandsPosTester.brandLinkToken!!, false) {
            shopifyCollectionForPerformanceTrackingPullerJobHandler.handleInTokenScope(
                job = ShopifyCollectionForPerformanceTrackingPullerJob(
                    identifierToken = brandsPosTester.brandLinkToken!!,
                ),
            )
        }
    }

    private fun getCollectionExternalId(): String {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
                .shopifyPerformanceTrackingSetting!!
                .shopifyCollection!!
                .external_id
        }
    }

    private fun getCollectionId(): Id<DbShopifyCollection> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
                .shopifyPerformanceTrackingSetting!!
                .shopifyCollection!!
                .id
        }
    }

    private fun setExternalProducts(externalProductIds: List<String>, publishedToShopifyOnlineStore: Boolean) {
        val merchantDataStore = shopifyMerchantDataStores.merchantDataStores.getValue(SHOPIFY_STORE_ID)
        val externalProducts = externalProductIds.map { externalProductId ->
            GetProductsInCollectionPaginatedGraphQLProduct(
                id = externalProductId,
                title = "$PRODUCT_PREFIX$externalProductId",
                status = ProductStatus.ACTIVE,
                publishedOnPublication = true,
                publishedAt = if (publishedToShopifyOnlineStore) DEFAULT_PUBLISH_AT_STRING else null,
                descriptionHtml = "$DESCRIPTION_PREFIX$externalProductId",
                variants = GetProductsInCollectionPaginatedGraphQLProductVariantConnection(
                    nodes = listOf(
                        GetProductsInCollectionPaginatedGraphQLProductVariant(
                            id = "$VARIANT_ID_PREFIX$externalProductId-1",
                            sku = "$SKU_PREFIX$externalProductId",
                            inventoryQuantity = 5,
                            media = GetProductsInCollectionPaginatedGraphQLMediaConnection(
                                nodes = listOf(
                                    GetProductsInCollectionPaginatedGraphQLMediaImage(
                                        id = "$IMAGE_ID_PREFIX$externalProductId",
                                    ),
                                ),
                            ),
                        ),
                        GetProductsInCollectionPaginatedGraphQLProductVariant(
                            id = "$VARIANT_ID_PREFIX$externalProductId-2",
                            sku = "$SKU_PREFIX$externalProductId",
                            inventoryQuantity = 10,
                            media = GetProductsInCollectionPaginatedGraphQLMediaConnection(
                                nodes = listOf(
                                    GetProductsInCollectionPaginatedGraphQLMediaImage(
                                        id = "$IMAGE_ID_PREFIX$externalProductId",
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
                media = GetProductsInCollectionPaginatedGraphQLMediaConnection2(
                    nodes = listOf(
                        GetProductsInCollectionPaginatedGraphQLMediaImage2(
                            id = "$IMAGE_ID_PREFIX$externalProductId",
                            status = MediaStatus.READY,
                            image = GetProductsInCollectionPaginatedGraphQLImage(
                                url = "$IMAGE_PREFIX$externalProductId$IMAGE_SUFFIX",
                            ),
                        ),
                    ),
                ),
            )
        }
        merchantDataStore.collectionProducts[getCollectionExternalId().toLong()] = externalProducts
    }

    private fun setSharePerformanceDataWithFaire(sharePerformanceDataWithFaire: Boolean) {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    shopify_settings = BrandShopifySettings(
                        shareShopifyPerformanceDataWithFaire = sharePerformanceDataWithFaire,
                    ),
                ),
            ),
        )
    }

    private fun removeCollectionFromShopify() {
        val merchantDataStore = shopifyMerchantDataStores.merchantDataStores.getValue(SHOPIFY_STORE_ID)
        merchantDataStore.collectionProducts.remove(getCollectionExternalId().toLong())
    }
}

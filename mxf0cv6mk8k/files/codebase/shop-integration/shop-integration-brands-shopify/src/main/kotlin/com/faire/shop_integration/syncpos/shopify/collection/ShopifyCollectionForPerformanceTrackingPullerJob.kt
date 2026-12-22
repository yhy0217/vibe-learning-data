package com.faire.shop_integration.syncpos.shopify.collection

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler.AbortJobException
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_PAGE_SIZE
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_REQUEST_LIMIT
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireSalesChannelPublicationProvider
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.sync.shopify.CreateOrDeleteShopifyCollectionForPerformanceTrackingJob
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLCollectionClient
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductsFirehoseRecorder.ShopifyCollectionProductRecord
import com.faire.syncjobs.jobs.SyncJob
import com.faire.syncjobs.jobs.SyncJobHandler
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.graphql.client.shopify.generated.getproductsincollectionpaginated.Product as GetProductsInCollectionPaginatedGraphQLProduct

internal data class ShopifyCollectionForPerformanceTrackingPullerJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    override val syncAll: Boolean = false,
) : SyncJob<RETAILER_POS_BRAND_LINK>

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)
internal class ShopifyCollectionForPerformanceTrackingPullerJobHandler @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val shopifyGraphQLCollectionClient: ShopifyGraphQLCollectionClient,
    private val transactor: Transactor,
    private val settings: Settings,
    private val dbShopifyCollectionProductRankFactory: DbShopifyCollectionProductRank.Factory,
    private val shopifyCollectionProductsFirehoseRecorder: ShopifyCollectionProductsFirehoseRecorder,
    private val gson: Gson,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val faireSalesChannelPublicationProvider: FaireSalesChannelPublicationProvider,
) :
    SyncJobHandler<RETAILER_POS_BRAND_LINK, ShopifyCollectionForPerformanceTrackingPullerJob>(
        syncConfig = ShopifyCollectionForPerformanceTrackingPullerConfig,
    ) {

    override fun handleSyncJob(
        job: ShopifyCollectionForPerformanceTrackingPullerJob,
        lockRefresher: JobLocker.LockRefresher,
    ): JobRun {
        val (collectionId, collectionExternalId) = transactor.callReplicaReadOnly { session ->
            val dbShopifyCollection = getDbShopifyCollectionForPerformanceTracking(
                session = session,
                brandLinkToken = job.identifierToken,
                isBeforeFetchingProducts = true,
            )
            dbShopifyCollection.id to dbShopifyCollection.external_id
        }

        val faireSalesChannelPublicationId = brandLinkScoping.posCredentials?.let {
            faireSalesChannelPublicationProvider.get(it)?.id
        }

        return pullShopifyCollectionProductsAndPersist(
            collectionExternalId = collectionExternalId,
            collectionId = collectionId,
            brandLinkToken = job.identifierToken,
            faireSalesChannelPublicationId = faireSalesChannelPublicationId,
        )
    }

    private fun pullShopifyCollectionProductsAndPersist(
        collectionExternalId: String,
        collectionId: Id<DbShopifyCollection>,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        faireSalesChannelPublicationId: String?,
    ): JobRun {
        val collectionProducts = getProductsInShopifyCollectionPaginated(
            collectionExternalId,
            brandLinkToken,
            faireSalesChannelPublicationId,
        )

        transactor.callPrimaryReadOnly { session ->
            getDbShopifyCollectionForPerformanceTracking(
                session = session,
                brandLinkToken = brandLinkToken,
                isBeforeFetchingProducts = false,
            )
        }

        upsertCollectionProductRanks(collectionId, collectionProducts)

        shopifyCollectionProductsFirehoseRecorder.sendToFirehose(
            productRecords = collectionProducts.mapIndexed { index, product ->
                convertToFirehoseRecord(
                    product,
                    index,
                    collectionId.longValue(),
                )
            },
        )
        return JobRun.done()
    }

    private fun upsertCollectionProductRanks(
        collectionId: Id<DbShopifyCollection>,
        collectionProducts: Set<GetProductsInCollectionPaginatedGraphQLProduct>,
    ) {
        transactor.callPrimary { session ->
            val existingRanksByExternalId = ShopifyCollectionProductRankQueries
                .findByCollectionId(session, collectionId)
                .associateBy { it.shopifyProductExternalId }
            val fetchedExternalIds = mutableSetOf<String>()

            for ((index, product) in collectionProducts.withIndex()) {
                fetchedExternalIds.add(product.id)
                val existingRank = existingRanksByExternalId[product.id]
                if (existingRank != null) {
                    existingRank.position = index
                    session.save(existingRank)
                } else {
                    dbShopifyCollectionProductRankFactory.create(
                        session = session,
                        shopifyProductExternalId = product.id,
                        collectionId = collectionId,
                        position = index,
                    )
                }
            }

            existingRanksByExternalId
                .filterKeys { it !in fetchedExternalIds }
                .values
                .forEach { session.delete(it) }
        }
    }

    private fun convertToFirehoseRecord(
        product: GetProductsInCollectionPaginatedGraphQLProduct,
        rank: Int,
        collectionId: Long,
    ): ShopifyCollectionProductRecord {
        return ShopifyCollectionProductRecord(
            collectionId = collectionId,
            externalId = product.id,
            rank = rank,
            title = product.title,
            descriptionHtml = product.descriptionHtml,
            publishedToSalesChannel = product.publishedOnPublication ?: false,
            publishedToShopifyOnlineStore = product.publishedAt?.isNotEmpty() == true,
            variantInventoryQuantitySum = product.variants.nodes.sumOf { it.inventoryQuantity ?: 0 },
            status = product.status,
            productJson = gson.toJson(product),
            createdAt = clock.currentInstant(),
        )
    }

    private fun getProductsInShopifyCollectionPaginated(
        externalIdOfCollection: String,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        faireSalesChannelPublicationId: String?,
    ):
        Set<GetProductsInCollectionPaginatedGraphQLProduct> {
        val pageSize = settings.get(SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_PAGE_SIZE)
        val numProductsToFetch = settings.get(SHOPIFY_GRAPHQL_GET_PRODUCTS_IN_COLLECTION_REQUEST_LIMIT)

        val externalProducts: MutableSet<GetProductsInCollectionPaginatedGraphQLProduct> = mutableSetOf()
        var after: String? = null
        var hasNextPage = true

        while (hasNextPage && externalProducts.size < numProductsToFetch) {
            val productConnection = shopifyGraphQLCollectionClient.getProductsInCollectionPaginated(
                posCredentials = brandLinkScoping.posCredentials!!,
                collectionId = externalIdOfCollection,
                numProductsToGet = minOf(
                    pageSize,
                    numProductsToFetch - externalProducts.size,
                ),
                after = after,
                publicationId = faireSalesChannelPublicationId,
            ) ?: handleProductConnectionNull(brandLinkToken, externalIdOfCollection)

            val productsInIter = productConnection.nodes.toSet()
            externalProducts.addAll(productsInIter)
            hasNextPage = productConnection.pageInfo.hasNextPage
            after = productConnection.pageInfo.endCursor
        }
        return externalProducts
    }

    private fun handleProductConnectionNull(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        externalIdOfCollection: String,
    ): Nothing {
        jobPublisher.publish(
            CreateOrDeleteShopifyCollectionForPerformanceTrackingJob(
                identifierToken = brandLinkToken,
            ),
        )
        throw AbortJobException(
            "Products not found for [collectionId=$externalIdOfCollection], published job to re-create collection.",
        )
    }

    private fun getDbShopifyCollectionForPerformanceTracking(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        isBeforeFetchingProducts: Boolean,
    ): DbShopifyCollection {
        val suffix = "- ${if (isBeforeFetchingProducts) "before" else "after"} fetching products"
        val shopifyPerformanceTrackingSetting = BrandLinkQueries.findByToken(session, brandLinkToken)
            .shopifyPerformanceTrackingSetting
            ?: throw SkipJobException("No Shopify performance tracking setting $suffix")

        if (!shopifyPerformanceTrackingSetting.shareShopifyPerformanceDataWithFaire) {
            throw SkipJobException("Shopify performance is not shared with Faire $suffix")
        }

        if (shopifyPerformanceTrackingSetting.shopifyCollection == null) {
            throw SkipJobException("No Shopify Collection to sync $suffix")
        }

        return shopifyPerformanceTrackingSetting.shopifyCollection!!
    }
}

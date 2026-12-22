package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.metrics.MetricsClient
import com.faire.persistence.Transactor
import com.faire.product.ApparelCollectionsSetting.MIN_PRODUCTS_IN_PRODUCT_BASED_COLLECTION
import com.faire.product_based_collections.NewProductBasedCollectionInsightResult.Create
import com.faire.product_based_collections.NewProductBasedCollectionInsightResult.Expire
import com.faire.product_based_collections.NewProductBasedCollectionInsightResult.NoOp
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.retailer.RetailerBrandInsight
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductBasedCollectionContent
import com.faire.retailers.insights.RetailerBrandInsightWriter
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val NO_CHANGE = "faire.retailer_brand_insights.new_product_based_collection.no_change"
private const val CREATE = "faire.retailer_brand_insights.new_product_based_collection.create"
private const val EXPIRE = "faire.retailer_brand_insights.new_product_based_collection.expire"

@Singleton
@TagProductArea(ProductArea.APPAREL_COLLECTIONS)
internal class RetailerBrandInsightNewProductBasedCollectionJobHandler @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val retailerBrandInsightWriter: RetailerBrandInsightWriter,
    private val metricsClient: MetricsClient,
) : JobHandler<RetailerBrandInsightNewProductBasedCollectionJob> {

    override fun handle(job: RetailerBrandInsightNewProductBasedCollectionJob): JobRun {
        val minProductCount = settings.get(MIN_PRODUCTS_IN_PRODUCT_BASED_COLLECTION)
        val newProductBasedCollectionInsightResult = transactor.callPrimaryReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, job.productBasedCollectionToken)

            val brandToken = dbProductBasedCollection.brand.token
            val createdAt = dbProductBasedCollection.createdAt
            when {
                dbProductBasedCollection.type != ProductBasedCollectionType.COLLECTION -> NoOp
                dbProductBasedCollection.state != ProductBasedCollectionState.PUBLISHED -> Expire(brandToken)
                dbProductBasedCollection.items.size < minProductCount -> Expire(brandToken)
                dbProductBasedCollection.updatedAt > dbProductBasedCollection.createdAt.plusMonths(2) -> NoOp
                else -> Create(brandToken, createdAt)
            }
        }

        when (newProductBasedCollectionInsightResult) {
            is Expire -> {
                retailerBrandInsightWriter.updateOrExpireRetailerBrandInsights(
                    brandToken = newProductBasedCollectionInsightResult.brandToken,
                    content = NewProductBasedCollectionContent(job.productBasedCollectionToken),
                    insightType = RetailerBrandInsight.InsightType.NEW_PRODUCT_BASED_COLLECTION,
                )
                metricsClient.incrementCounter(identifier = EXPIRE)
            }
            is Create -> {
                retailerBrandInsightWriter.createOrUpdateRetailerBrandInsight(
                    brandToken = newProductBasedCollectionInsightResult.brandToken,
                    retailerToken = null,
                    content = NewProductBasedCollectionContent(job.productBasedCollectionToken),
                    insightType = RetailerBrandInsight.InsightType.NEW_PRODUCT_BASED_COLLECTION,
                    availableAt = newProductBasedCollectionInsightResult.createdAt,
                    expiresAt = newProductBasedCollectionInsightResult.createdAt.plusMonths(2),
                )
                metricsClient.incrementCounter(identifier = CREATE)
            }
            is NoOp -> metricsClient.incrementCounter(identifier = NO_CHANGE)
        }

        return JobRun.done()
    }
}

private sealed interface NewProductBasedCollectionInsightResult {
    class Expire(val brandToken: Token<BRAND>) : NewProductBasedCollectionInsightResult
    class Create(val brandToken: Token<BRAND>, val createdAt: DateTime) : NewProductBasedCollectionInsightResult
    data object NoOp : NewProductBasedCollectionInsightResult
}

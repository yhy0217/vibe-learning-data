package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.CreateShopifyProductResourceFeedbackRequest
import com.faire.proto.shopify.ShopifyResourceFeedback
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailureIf
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.FeedbackState
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.Labels
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.ResourceAge
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.net.HttpURLConnection
import java.time.Duration
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_OTHER)

internal data class PostShopifyProductResourceFeedbackJob(
    override val identifierToken: Token<RETAILER_POS_LINK>,
    val dbPosProductId: Id<DbPosProduct>,

    @Deprecated("Not required anymore")
    val faireBrandShopCurrency: CurrencyUnit? = null,
) : TokenContextJob<RETAILER_POS_LINK>

/**
 * This class sends product feedback to Shopify for a given product based on the output of
 * the bound instances of [ShopifyProductResourceFeedbackGenerator].
 *
 * As of Shopify's 2024-01 API version, we can send up to ten messages per product,
 * each of which can be up to 100 characters long.
 * Every message must must start with an upper case letter and end with a period.
 *
 * For more details see
 * [Shopify's API documentation](https://shopify.dev/docs/api/admin-rest/2024-01/resources/product-resourcefeedback).
 */
@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class PostShopifyProductResourceFeedbackJobHandler @Inject constructor(
    private val productResourceFeedbackGenerators: Set<ShopifyProductResourceFeedbackGenerator>,
    private val transactor: Transactor,
    private val shopifyClient: ShopifyClient,
    private val clock: Clock,
) : TokenScopedJobHandler<RETAILER_POS_LINK, PostShopifyProductResourceFeedbackJob>() {
    override fun handleInTokenScope(job: PostShopifyProductResourceFeedbackJob): JobRun {
        val hasMissingFaireProducts = transactor.callPrimaryReadOnly { session ->
            val faireProductTokens = BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = job.identifierToken,
                posProductId = job.dbPosProductId,
            )
            val persistedFaireProductTokens = FaireBrandProductQueries.findPersistedTokens(session, faireProductTokens)
            persistedFaireProductTokens.size != faireProductTokens.size
        }
        if (hasMissingFaireProducts) {
            return JobRun.tryLater(
                message = "DbFaireBrandProduct not yet replicated",
                duration = Duration.ofMinutes(1L),
            )
        }

        val feedbackMessages = productResourceFeedbackGenerators.flatMap { feedbackGenerator ->
            try {
                feedbackGenerator.generate(job.identifierToken, job.dbPosProductId)
            } catch (exception: RuntimeException) {
                logger.error(
                    exception,
                    "Failed to generate product feedback",
                    metadata = mapOf(
                        "generator" to (feedbackGenerator::class.simpleName ?: "unknown"),
                    ),
                )
                listOf()
            }
        }

        val (linkingData, shopifyProductFeedbackData) = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(job.dbPosProductId)
            dbPosProduct.pos_link.toLinkingData() to ShopifyProductFeedbackData(
                shopifyProductId = dbPosProduct.external_id,
                shopifyProductUpdatedAt = dbPosProduct.external_updated_at,
            )
        }

        val now = clock.currentInstant()
        val feedbackState = if (feedbackMessages.isEmpty()) {
            FeedbackState.SUCCESS
        } else {
            FeedbackState.REQUIRES_ACTION
        }

        ShopifyProductResourceFeedbackPostedMetric.increment(
            Labels.FEEDBACK_STATE withValue feedbackState,
            Labels.RESOURCE_AGE withValue ResourceAge.of(
                Duration.between(shopifyProductFeedbackData.shopifyProductUpdatedAt, now),
            ).label,
        )

        try {
            shopifyClient.createProductResourceFeedback(
                posCredentials = linkingData.toPosCredentials(),
                productId = shopifyProductFeedbackData.shopifyProductId,
                request = CreateShopifyProductResourceFeedbackRequest(
                    resourceFeedback = ShopifyResourceFeedback(
                        state = when (feedbackState) {
                            FeedbackState.SUCCESS -> ShopifyClient.RESOURCE_FEEDBACK_SUCCESS_STATE
                            FeedbackState.REQUIRES_ACTION -> ShopifyClient.RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE
                        },
                        messages = feedbackMessages,
                        resourceUpdatedAt = shopifyProductFeedbackData.shopifyProductUpdatedAt.toString(),
                        feedbackGeneratedAt = now.toString(),
                    ),
                ),
            )
        } catch (e: ApiFailureException) {
            logger.logFailureIf(e) { e.failure.httpCode != HttpURLConnection.HTTP_NOT_FOUND }
        }

        return JobRun.done()
    }

    data class ShopifyProductFeedbackData(
        val shopifyProductId: String,
        val shopifyProductUpdatedAt: Instant,
    )
}

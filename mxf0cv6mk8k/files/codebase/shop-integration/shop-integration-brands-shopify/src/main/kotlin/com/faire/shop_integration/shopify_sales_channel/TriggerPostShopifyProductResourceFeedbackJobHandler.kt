package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class TriggerPostShopifyProductResourceFeedbackJobHandler @Inject constructor(
    private val settings: Settings,
) :
    DebouncerJobHandler<
        TriggerPostShopifyProductResourceFeedbackJob,
        PostShopifyProductResourceFeedbackJob,
        TriggerPostShopifyProductResourceFeedbackJobHandler.DedupeKey,
        >() {

    data class DedupeKey(
        val posLinkToken: Token<RETAILER_POS_LINK>,
        val posProductId: Id<DbPosProduct>,
    )

    override fun getDebouncePeriod(): Duration =
        Duration.standardMinutes(
            settings.get(TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES).toLong(),
        )

    override fun getKeys(job: TriggerPostShopifyProductResourceFeedbackJob): Set<DedupeKey> =
        setOf(DedupeKey(posLinkToken = job.posLinkToken, posProductId = job.posProductId))

    override fun getId(key: DedupeKey): String =
        "${key.posLinkToken.id}:${key.posProductId}"

    override fun createDebouncedJobs(
        keys: Set<DedupeKey>,
        initialJob: TriggerPostShopifyProductResourceFeedbackJob,
    ): List<PostShopifyProductResourceFeedbackJob> =
        keys.map { key ->
            PostShopifyProductResourceFeedbackJob(
                identifierToken = key.posLinkToken,
                dbPosProductId = key.posProductId,
            )
        }
}

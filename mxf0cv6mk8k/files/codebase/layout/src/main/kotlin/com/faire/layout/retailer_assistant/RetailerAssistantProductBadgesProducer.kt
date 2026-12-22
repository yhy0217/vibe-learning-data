package com.faire.layout.retailer_assistant

import com.faire.badges.BadgeDataProviderV2
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantVisiblePageProductsProducer.VisiblePageProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.Badge.BadgeType
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val PRODUCT_BADGES_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Fetches bestseller badges for visible products from [BadgeDataProviderV2]. Runs as its own
 * time-bounded node so a timeout or failure leaves
 * `RetailerAssistantProduct.Performance.isFaireBestSeller` and `isBrandBestSeller` unset without
 * failing the request.
 */
@Singleton
internal class RetailerAssistantProductBadgesProducer @Inject constructor(
    private val badgeDataProviderV2: BadgeDataProviderV2,
) : Producer {
    override val timeout: Duration = PRODUCT_BADGES_TIMEOUT

    @Produces
    fun produces(
        @VisiblePageProducts pageProductsByToken: Map<Token<PRODUCT>, RetailerAssistantPageProduct>,
    ): Map<Token<PRODUCT>, List<BadgeType>> {
        if (pageProductsByToken.isEmpty()) return mapOf()

        return pageProductsByToken.keys
            .asSequence()
            .chunked(FaireDynamoDBClient.MAX_BATCH_OPERATION_LIMIT)
            .flatMap { chunk -> badgeDataProviderV2.get(chunk).entries }
            .associate { (token, badges) -> token to badges }
    }
}

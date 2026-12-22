package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.syncjobs.jobs.TokenContextJob
import com.graphql.client.shopify.generated.ID

internal data class RemoveFaireSalesChannelForShopifyProductChunkJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val posProductExternalIds: Set<String>,
    val salesChannelPublicationId: ID,
    val isScheduledSalesChannelRemoval: Boolean = false,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken: Token<RETAILER_POS_LINK> = posLinkToken
}

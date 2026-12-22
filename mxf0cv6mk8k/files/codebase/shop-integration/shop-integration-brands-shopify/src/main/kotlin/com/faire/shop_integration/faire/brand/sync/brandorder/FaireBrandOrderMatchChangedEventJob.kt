package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.syncjobs.jobs.TokenContextJob

/**
 * Job for handling event when a brand order match changes
 *
 * This job is published by PullSingleFaireBrandOrderJob and creates a PushSingleBrandOrderToShopifyJob
 *
 * This requires an event pub-sub model, but since there is exactly 1 publisher and 1 subscriber, this is simplest to
 * implement using a job
 */
internal data class FaireBrandOrderMatchChangedEventJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
    val brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.syncjobs.jobs.TokenContextJob

/**
 * Job to create a product on Faire for a given POS product.
 */
internal data class CreateFaireBrandProductJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posProductId: Id<DbPosProduct>,
    val changeSet: ChangeSet? = null,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK> = brandLinkToken
}

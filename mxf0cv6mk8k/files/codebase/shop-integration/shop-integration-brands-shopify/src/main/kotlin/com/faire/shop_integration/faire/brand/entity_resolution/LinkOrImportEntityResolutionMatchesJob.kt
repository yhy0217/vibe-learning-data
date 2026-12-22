package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenContextJob

/**
 * Links, suggests or imports the Shopify variants from one finished entity resolution run, a page of products at a time.
 * Each job handles one page and publishes the next, so a large catalog never runs in one long transaction.
 *
 * @property lastSortKey the run item key the previous page ended at, or null for the first page. It must match the
 *   request's cursor, so a duplicate or stale job cannot apply a page twice.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal data class LinkOrImportEntityResolutionMatchesJob(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
    val lastSortKey: String?,
) : TokenContextJob<RETAILER_POS_BRAND_LINK> {
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK> = brandLinkToken
}

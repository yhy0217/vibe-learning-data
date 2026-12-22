package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.syncjobs.jobs.TokenContextJob

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal data class CreateEntityResolutionRequestJob(
    override val identifierToken: Token<RETAILER_POS_BRAND_LINK>,
) : TokenContextJob<RETAILER_POS_BRAND_LINK>

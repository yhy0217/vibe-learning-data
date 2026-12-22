package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.syncjobs.jobs.TokenContextJob

internal data class UnlistFaireProductJob(
    override val identifierToken: Token<PRODUCT>,
) : TokenContextJob<PRODUCT>

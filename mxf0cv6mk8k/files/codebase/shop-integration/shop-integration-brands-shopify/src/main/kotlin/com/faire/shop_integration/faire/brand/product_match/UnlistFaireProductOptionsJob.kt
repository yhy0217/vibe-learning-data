package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.syncjobs.jobs.TokenContextJob

internal data class UnlistFaireProductOptionsJob(
    override val identifierToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val productOptionTokens: Set<Token<PRODUCT_OPTION>>,
) : TokenContextJob<PRODUCT>

package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal data class BestsellerProducts(
    val productTokens: List<Token<PRODUCT>>,
    val postSlottingCandidateSetId: String?,
)

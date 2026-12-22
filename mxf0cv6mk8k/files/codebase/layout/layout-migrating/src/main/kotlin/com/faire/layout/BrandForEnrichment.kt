package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

data class BrandForEnrichment(
    val token: Token<BRAND>,
    val impressionId: String? = null,
)

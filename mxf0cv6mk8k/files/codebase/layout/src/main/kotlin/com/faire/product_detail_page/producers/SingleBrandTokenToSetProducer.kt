package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SingleBrandTokenToSetProducer @Inject constructor() : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Set<Token<BRAND>> = setOf(brandToken)
}

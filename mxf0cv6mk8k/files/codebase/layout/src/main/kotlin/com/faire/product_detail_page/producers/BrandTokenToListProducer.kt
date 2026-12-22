package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
internal class BrandTokenToListProducer @Inject constructor() : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): List<Token<BRAND>> = listOf(brandToken)
}

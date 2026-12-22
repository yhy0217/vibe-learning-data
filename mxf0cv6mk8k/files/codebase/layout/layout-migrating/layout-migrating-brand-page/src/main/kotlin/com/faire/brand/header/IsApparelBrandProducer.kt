package com.faire.brand.header

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class IsApparelBrandProducer @Inject internal constructor(
    private val activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
) : Producer {
    @Produces
    fun produce(brandToken: Token<BRAND>): Boolean {
        return activeApparelBrandTokensCache.isApparelBrand(brandToken)
    }
}

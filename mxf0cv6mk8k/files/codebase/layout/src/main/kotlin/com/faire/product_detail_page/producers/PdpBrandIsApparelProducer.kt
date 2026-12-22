package com.faire.product_detail_page.producers

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.PdpBrandIsApparel
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PdpBrandIsApparelProducer @Inject constructor(
    private val activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
) : Producer {
    @Produces
    @PdpBrandIsApparel
    fun produces(brand: Brand): Boolean {
        return activeApparelBrandTokensCache.isApparelBrand(brand.token!!.toToken<BRAND>())
    }
}

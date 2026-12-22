package com.faire.brand.shared

import com.faire.brand.seams.BrandPageShowroomBrandChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class IsShowroomBrandProducer @Inject internal constructor(
    private val showroomBrandChecker: BrandPageShowroomBrandChecker,
) : Producer {
    @Produces
    fun produce(brandToken: Token<BRAND>): Boolean {
        return showroomBrandChecker.isShowroomBrand(brandToken)
    }
}

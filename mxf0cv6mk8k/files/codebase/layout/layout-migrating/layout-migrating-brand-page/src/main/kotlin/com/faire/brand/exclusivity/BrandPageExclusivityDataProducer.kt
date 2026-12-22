package com.faire.brand.exclusivity

import com.faire.brand.BrandViewExclusivityData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandPageExclusivityDataProducer @Inject internal constructor(
    private val brandPageExclusivityCardBuilder: BrandPageExclusivityCardBuilder,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        exclusivityInfo: BrandPageExclusivityInfo?,
    ): BrandViewExclusivityData? {
        if (exclusivityInfo == null) return null

        return brandPageExclusivityCardBuilder.build(
            info = exclusivityInfo,
            brandToken = brandToken,
            isMobile = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true,
        )
    }
}

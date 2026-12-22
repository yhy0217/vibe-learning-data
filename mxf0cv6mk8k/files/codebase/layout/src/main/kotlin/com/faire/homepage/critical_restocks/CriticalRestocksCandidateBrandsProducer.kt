package com.faire.homepage.critical_restocks

import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCandidateBrandsProducer @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(30)

    @Produces
    fun produces(candidateProducts: CriticalRestocksCandidateProducts?): CriticalRestocksCandidateBrands {
        val brandTokens = candidateProducts?.products.orEmpty()
            .mapNotNullToSet { it.brandToken?.toToken<BRAND>() }
        if (brandTokens.isEmpty()) return CriticalRestocksCandidateBrands(mapOf())
        return CriticalRestocksCandidateBrands(layoutEntitiesProvider.getLayoutBrandsByToken(brandTokens))
    }
}

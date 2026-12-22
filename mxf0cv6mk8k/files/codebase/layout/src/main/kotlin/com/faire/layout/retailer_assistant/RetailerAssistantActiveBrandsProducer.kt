package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * The fetched brands a retailer can see: active and not internal. The other brands and their products are reported
 * as hidden.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantActiveBrandsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(@FetchedBrands brands: List<LayoutBrand>): Map<Token<BRAND>, LayoutBrand> {
        return brands
            .asSequence()
            .filter { it.active == true && it.isInternal != true }
            .mapNotNull { brand -> brand.token?.toToken<BRAND>()?.let { it to brand } }
            .toMap()
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class FetchedBrands

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class ActiveBrands
}

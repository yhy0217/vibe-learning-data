package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.RetailerZipCodeProtector
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ZipCodeProtectedBrandsProducer @Inject internal constructor(
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
    ): ZipCodeProtectedBrands {
        if (context.retailerTokenOptional == null) return ZipCodeProtectedBrands(setOf())

        val brandTokens = retailerZipCodeProtector.getBrands(context.retailerToken)

        return ZipCodeProtectedBrands(brandTokens)
    }

    data class ZipCodeProtectedBrands(
        val brandTokens: Set<Token<BRAND>>,
    )
}

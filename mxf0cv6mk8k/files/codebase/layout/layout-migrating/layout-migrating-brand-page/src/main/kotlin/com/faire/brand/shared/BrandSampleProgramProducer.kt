package com.faire.brand.shared

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.samples.BrandSampleProgram
import com.faire.samples.BrandSampleProgramFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandSampleProgramProducer @Inject internal constructor(
    private val brandSampleProgramFetcher: BrandSampleProgramFetcher,
) : Producer {
    @Produces
    fun produce(sessionData: SessionData, brandToken: Token<BRAND>): BrandSampleProgram? {
        val retailerToken = sessionData.retailerToken ?: return null
        return brandSampleProgramFetcher.fetch(brandToken, retailerToken)
    }
}

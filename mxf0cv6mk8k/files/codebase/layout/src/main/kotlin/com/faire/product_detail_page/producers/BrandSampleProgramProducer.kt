package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.IsFoodAndBeverageProduct
import com.faire.proto.samples.BrandSampleProgram
import com.faire.samples.BrandSampleProgramFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class BrandSampleProgramProducer @Inject constructor(
    private val brandSampleProgramFetcher: BrandSampleProgramFetcher,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        baseProductData: BaseProductProducer.BaseProductData,
        brandToken: Token<BRAND>,
        @IsFoodAndBeverageProduct isFoodAndBeverageProduct: Boolean,
    ): BrandSampleProgram {
        if (!isFoodAndBeverageProduct) return BrandSampleProgram(isSamplesEnabledForSession = false)

        return brandSampleProgramFetcher.fetch(
            brandToken = brandToken,
            retailerToken = sessionData.retailerToken,
            productName = baseProductData.userTranslatedProductName.translated,
        )
    }
}

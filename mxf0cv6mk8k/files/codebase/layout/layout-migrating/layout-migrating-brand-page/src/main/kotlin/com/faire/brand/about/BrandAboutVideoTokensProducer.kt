package com.faire.brand.about

import com.faire.brand.about.BrandAboutVideosProducer.BrandAboutVideoData
import com.faire.brand.about.producer_qualifiers.BrandVideoTokens
import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandAboutVideoTokensProducer @Inject internal constructor() : Producer {
    @Produces
    @BrandVideoTokens
    fun produce(brandAboutVideoData: BrandAboutVideoData): Set<Token<VIDEO>> {
        return brandAboutVideoData.brandVideos.mapNotNullToSet { it.video?.token?.toToken<VIDEO>() }
    }
}

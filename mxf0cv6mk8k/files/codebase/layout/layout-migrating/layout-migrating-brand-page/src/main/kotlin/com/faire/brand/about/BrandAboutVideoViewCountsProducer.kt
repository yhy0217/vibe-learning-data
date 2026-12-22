package com.faire.brand.about

import com.faire.brand.about.producer_qualifiers.BrandVideoTokens
import com.faire.brand.about.producer_qualifiers.VideoViewCounts
import com.faire.brand.seams.BrandPageVideoViewStatsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandAboutVideoViewCountsProducer @Inject internal constructor(
    private val videoViewStatsFetcher: BrandPageVideoViewStatsFetcher,
) : Producer {
    @Produces
    @VideoViewCounts
    fun produce(@BrandVideoTokens videoTokens: Set<Token<VIDEO>>): Map<Token<VIDEO>, Long> {
        if (videoTokens.isEmpty()) return mapOf()
        return videoViewStatsFetcher.getViewCounts(videoTokens)
    }
}

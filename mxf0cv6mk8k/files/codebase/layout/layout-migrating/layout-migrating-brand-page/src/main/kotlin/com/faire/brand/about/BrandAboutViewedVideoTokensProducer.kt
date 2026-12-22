package com.faire.brand.about

import com.faire.brand.about.producer_qualifiers.BrandVideoTokens
import com.faire.brand.about.producer_qualifiers.ViewedVideoTokens
import com.faire.brand.seams.BrandPageVideoViewStatsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandAboutViewedVideoTokensProducer @Inject internal constructor(
    private val videoViewStatsFetcher: BrandPageVideoViewStatsFetcher,
) : Producer {
    @Produces
    @ViewedVideoTokens
    fun produce(@BrandVideoTokens videoTokens: Set<Token<VIDEO>>, sessionData: SessionData): Set<Token<VIDEO>> {
        val retailerToken = sessionData.retailerToken
        if (retailerToken == null || videoTokens.isEmpty()) return setOf()
        return videoViewStatsFetcher.getViewedVideoTokens(retailerToken, videoTokens)
    }
}

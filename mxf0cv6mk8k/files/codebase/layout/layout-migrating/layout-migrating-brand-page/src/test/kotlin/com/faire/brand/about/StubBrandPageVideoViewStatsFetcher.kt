package com.faire.brand.about

import com.faire.brand.seams.BrandPageVideoViewStatsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.VIDEO

internal class StubBrandPageVideoViewStatsFetcher(
    private val counts: Map<Token<VIDEO>, Long> = mapOf(),
    private val viewed: Set<Token<VIDEO>> = setOf(),
) : BrandPageVideoViewStatsFetcher {
    var getViewCountsCalled = false
        private set

    var getViewedVideoTokensCalled = false
        private set

    override fun getViewCounts(videoTokens: Set<Token<VIDEO>>): Map<Token<VIDEO>, Long> {
        getViewCountsCalled = true
        return counts.filterKeys { it in videoTokens }
    }

    override fun getViewedVideoTokens(
        retailerToken: Token<RETAILER>,
        videoTokens: Set<Token<VIDEO>>,
    ): Set<Token<VIDEO>> {
        getViewedVideoTokensCalled = true
        return viewed.filter { it in videoTokens }.toSet()
    }
}

package com.faire.brand_page

import com.faire.brand.seams.BrandPageVideoViewStatsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.VIDEO
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * No video has views and no retailer has viewed any until `brand_video_views` is replicated. Counting VIEW events
 * per video from the replica comes with it.
 */
@Singleton
internal class LayoutBrandPageVideoViewStatsFetcher @Inject constructor() : BrandPageVideoViewStatsFetcher {
    override fun getViewCounts(videoTokens: Set<Token<VIDEO>>): Map<Token<VIDEO>, Long> {
        return mapOf()
    }

    override fun getViewedVideoTokens(
        retailerToken: Token<RETAILER>,
        videoTokens: Set<Token<VIDEO>>,
    ): Set<Token<VIDEO>> {
        return setOf()
    }
}

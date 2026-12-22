package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.VIDEO

interface BrandPageVideoViewStatsFetcher {
    /**
     * View counts for the given videos.
     *
     * Semantics to reproduce (`VideoEventQueries.getViewCountsForVideos`):
     * - Only VIEW events by a retailer count. A view with no retailer (logged out) is not counted.
     * - A video with no counted views has NO key in the map. It is not mapped to 0. Callers treat a missing key as
     *   "view count unset" and leave the field unset on the wire, which is different from a count of 0.
     */
    fun getViewCounts(videoTokens: Set<Token<VIDEO>>): Map<Token<VIDEO>, Long>

    /**
     * The subset of [videoTokens] that the retailer has viewed at least once (at least one VIEW event by this
     * retailer). A video the retailer has not viewed is absent from the result.
     */
    fun getViewedVideoTokens(retailerToken: Token<RETAILER>, videoTokens: Set<Token<VIDEO>>): Set<Token<VIDEO>>
}

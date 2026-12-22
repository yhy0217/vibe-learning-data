package com.faire.brand_page

import com.faire.brand.seams.BrandPageBrandVideoFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.proto.video.BrandVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Every brand has no videos and a total count of zero until brand videos are replicated. Reading the replica
 * (PUBLISHED, PUBLIC and PROCESSED videos, featured first, then newest first, localized for the request locale)
 * comes with it.
 */
@Singleton
internal class LayoutBrandPageBrandVideoFetcher @Inject constructor() : BrandPageBrandVideoFetcher {
    override fun listVideos(
        brandToken: Token<BRAND>,
        isOwner: Boolean,
        pageSize: Int,
        pageNumber: Int,
    ): QueryResultWithTotalCount<BrandVideo> {
        return QueryResultWithTotalCount(totalCount = 0L, results = listOf())
    }
}

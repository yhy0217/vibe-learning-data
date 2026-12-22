package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.proto.video.BrandVideo

interface BrandPageBrandVideoFetcher {
    /**
     * A page of the brand's videos for display on the brand page.
     *
     * Semantics to reproduce:
     * - Only videos whose brand-video state is PUBLISHED, whose visibility is PUBLIC and whose underlying video state
     *   is PROCESSED are returned. Anything unpublished, private or still processing is excluded. Brand-page listing
     *   always applies those three filters, for owners too.
     * - An inactive brand has no videos unless [isOwner] is true: the brand's own users and employees still see the
     *   videos of an inactive brand (`RealBrandVideoCRUDService.list`).
     * - [pageNumber] and [pageSize] paginate that filtered list.
     */
    fun listVideos(
        brandToken: Token<BRAND>,
        isOwner: Boolean,
        pageSize: Int,
        pageNumber: Int,
    ): QueryResultWithTotalCount<BrandVideo>
}

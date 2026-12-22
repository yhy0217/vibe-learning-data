package com.faire.brand.about

import com.faire.brand.seams.BrandPageBrandVideoFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.paginationDataForSearchResults
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PaginationData
import com.faire.proto.video.BrandVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BRAND_VIDEOS_PAGE_SIZE = 3
private const val BRAND_VIDEOS_PAGE_NUMBER = 1

@Singleton
class BrandAboutVideosProducer @Inject internal constructor(
    private val brandVideoFetcher: BrandPageBrandVideoFetcher,
) : Producer {
    @Produces
    fun produce(sessionData: SessionData, brandToken: Token<BRAND>): BrandAboutVideoData {
        val result = brandVideoFetcher.listVideos(
            brandToken = brandToken,
            isOwner = sessionData.isEmployeeOrUserOf(brandToken),
            pageSize = BRAND_VIDEOS_PAGE_SIZE,
            pageNumber = BRAND_VIDEOS_PAGE_NUMBER,
        )

        val paginationData = result.paginationDataForSearchResults(
            pageSize = BRAND_VIDEOS_PAGE_SIZE,
            pageNumber = BRAND_VIDEOS_PAGE_NUMBER,
        )

        return BrandAboutVideoData(
            brandVideos = result.results,
            brandVideoPaginationData = paginationData,
        )
    }

    data class BrandAboutVideoData(
        val brandVideos: List<BrandVideo>,
        val brandVideoPaginationData: PaginationData?,
    )
}

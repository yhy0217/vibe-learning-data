package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.product.LayoutProductVideosFetcher
import com.faire.pdp.producers.StagedProductVideoExperiment
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.video.ProductVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_VIDEOS_PER_PAGE = 20

/**
 * Loads the product's published videos, followed by the STAGED videos [StagedProductVideoExperiment] shows.
 *
 * Mirrors the monolith producer of the same name in `backend-product-details-page`: videos are only served to a
 * logged-in session, and the gate is evaluated before the read so a logged-out session never hits the data source.
 * [LayoutProductVideosFetcher] reads the Layout replica and returns the same page as the monolith (page 1, size 20,
 * source `updatedAt` descending).
 */
@Singleton
internal class ProductVideosProducer @Inject constructor(
    private val productVideosFetcher: LayoutProductVideosFetcher,
    private val stagedProductVideoExperiment: StagedProductVideoExperiment,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>, sessionData: SessionData): List<ProductVideo> {
        if (!sessionData.isLoggedIn) return listOf()

        val publishedProductVideos = productVideosFetcher.getPublishedForProduct(productToken)

        if (publishedProductVideos.size >= MAX_VIDEOS_PER_PAGE) return publishedProductVideos

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return publishedProductVideos
        val stagedProductVideos = stagedProductVideoExperiment.stagedVideosToShow(
            retailerSessionData = retailerSessionData,
            hasStagedVideos = { importBatchId ->
                productVideosFetcher.hasStagedForProductInBatch(productToken, importBatchId)
            },
            loadStagedVideos = { importBatchId ->
                productVideosFetcher.getStagedForProductInBatch(productToken, importBatchId)
            },
        )
        return (publishedProductVideos + stagedProductVideos).take(MAX_VIDEOS_PER_PAGE)
    }
}

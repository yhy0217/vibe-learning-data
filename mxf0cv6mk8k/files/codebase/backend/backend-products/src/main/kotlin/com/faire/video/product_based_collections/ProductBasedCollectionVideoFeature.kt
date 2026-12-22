package com.faire.video.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.state_machine.StateTransition.Result
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductBasedCollectionVideo
import com.faire.proto.data.Video
import com.faire.video.VideoFeature
import com.faire.video.VideoOwnerAccessResult
import com.faire.video.VideoQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.APPAREL_COLLECTIONS)

@TagProductArea(ProductArea.APPAREL_COLLECTIONS)
@Singleton
internal class ProductBasedCollectionVideoFeature @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
    private val clock: Clock,
) : VideoFeature {
    override fun checkOwnerAccess(videoToken: Token<VIDEO>): VideoOwnerAccessResult {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.brandToken == null) {
            return VideoOwnerAccessResult.NOT_USED_BY_FEATURE
        }

        val ownerToken = getOwningBrandIfRelevant(videoToken) ?: return VideoOwnerAccessResult.NOT_USED_BY_FEATURE

        return if (!sessionData.isEmployeeOrUserOf(ownerToken)) {
            VideoOwnerAccessResult.INVALID_SESSION
        } else {
            VideoOwnerAccessResult.OWNED_BY_SESSION
        }
    }

    override fun getOwningBrandIfRelevant(videoToken: Token<VIDEO>): Token<BRAND>? {
        return transactor.callPrimaryReadOnly { session ->
            ProductBasedCollectionVideoQueries.findOwningBrandUsingVideoToken(session, videoToken)
        }
    }

    override fun handleVideoUpdated(videoToken: Token<VIDEO>): Boolean {
        getOwningBrandIfRelevant(videoToken) ?: return false

        val nextProductBasedCollectionVideoState = transactor.callPrimaryReadOnly { session ->
            val dbVideo = VideoQueries.findByToken(session, videoToken)
            when (dbVideo.state) {
                Video.State.WAITING_FOR_UPLOAD, Video.State.UPLOADED, Video.State.PROCESSING ->
                    ProductBasedCollectionVideo.State.LOADING
                Video.State.PROCESSED -> ProductBasedCollectionVideo.State.PUBLISHED
                Video.State.PROCESSING_FAILED -> ProductBasedCollectionVideo.State.ERROR
            }
        }

        return updateStateForAllUsingVideo(videoToken, nextProductBasedCollectionVideoState)
    }

    private fun updateStateForAllUsingVideo(
        videoToken: Token<VIDEO>,
        newState: ProductBasedCollectionVideo.State,
    ): Boolean {
        return transactor.callPrimary { session ->
            val dbProductBasedCollectionVideos = ProductBasedCollectionVideoQueries.findAllUsingVideoToken(
                session,
                videoToken,
            )
            dbProductBasedCollectionVideos.map { dbProductBasedCollectionVideo ->
                if (dbProductBasedCollectionVideo.state == newState) {
                    return@map false
                }

                val validationResult = ProductBasedCollectionVideoStateMachine.checkTransition(
                    dbProductBasedCollectionVideo,
                    newState,
                ).result
                when (validationResult) {
                    is Result.Invalid -> {
                        logger.warn(
                            message = "Product based collection video state change from ${dbProductBasedCollectionVideo.state}" +
                                " to $newState was blocked: ${validationResult.error}",
                            metadata = mapOf("productBasedCollectionVideoToken" to dbProductBasedCollectionVideo.token),
                        )
                        false
                    }
                    is Result.Valid -> {
                        if (newState == ProductBasedCollectionVideo.State.PUBLISHED) {
                            dbProductBasedCollectionVideo.firstPublishedAt = dbProductBasedCollectionVideo.firstPublishedAt
                                ?: clock.currentDateTime()

                            // If there is no thumbnail set, we set it to the first thumbnail
                            val dbVideo = dbProductBasedCollectionVideo.video
                            dbVideo.thumbnailImage = dbVideo.thumbnailImage ?: dbVideo.generatedThumbnailImages.firstOrNull()
                            session.update(dbVideo)
                        }
                        dbProductBasedCollectionVideo.state = newState
                        session.update(dbProductBasedCollectionVideo)
                        true
                    }
                }
            }.any()
        }
    }
}

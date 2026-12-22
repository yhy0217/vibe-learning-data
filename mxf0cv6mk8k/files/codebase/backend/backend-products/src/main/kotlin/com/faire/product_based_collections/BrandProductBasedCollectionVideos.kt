package com.faire.product_based_collections

import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException.Type
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_VIDEO
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.ProductBasedCollectionVideo
import com.faire.video.product_based_collections.DbProductBasedCollectionVideo
import com.faire.video.product_based_collections.ProductBasedCollectionVideoQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandProductBasedCollectionVideos @Inject constructor(
    private val clock: Clock,
) {
    // This list is used for sort order for PBC search query result
    private val brandPortalCollectionVideoStates = listOf(
        ProductBasedCollectionVideo.State.LOADING,
        ProductBasedCollectionVideo.State.PUBLISHED,
        ProductBasedCollectionVideo.State.ERROR,
    )

    fun getBrandProductBasedCollectionVideos(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ): List<DbProductBasedCollectionVideo> {
        // Avoiding video queries when the collection type is not COLLECTION (e.g. LINE_SHEETS)
        if (dbProductBasedCollection.type != COLLECTION) return listOf()

        return ProductBasedCollectionVideoQueries.getVideosForProductBasedCollectionByStates(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            states = brandPortalCollectionVideoStates,
            maxResults = MAX_AMOUNT_OF_VIDEOS_PER_COLLECTION,
        )
    }

    fun replaceProductBasedCollectionVideos(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
        newProductBasedCollectionVideosList: List<ProductBasedCollectionVideo>,
    ): List<DbProductBasedCollectionVideo> {
        if (dbProductBasedCollection.type != COLLECTION) {
            if (newProductBasedCollectionVideosList.isNotEmpty()) {
                // If no exception is raised, the user might think that the videos were added to the collection, but they
                // would not be added. This could occur if the user rendered the collection editor when the setting was
                // on, but when the collection was saved, the setting was turned off
                throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_VIDEO_NOT_SUPPORTED)
            }
            return listOf()
        }

        if (newProductBasedCollectionVideosList.size > MAX_AMOUNT_OF_VIDEOS_PER_COLLECTION) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_MAX_NUMBER_OF_VIDEOS)
        }

        val currentActiveVideos = fetchActiveVideosForProductBasedCollection(session, dbProductBasedCollection)
        val currentVideosTokensSet = currentActiveVideos.mapToSet { it.token }

        val newVideoTokensSet = newProductBasedCollectionVideosList
            .mapNotNullToSet { it.token?.toToken<PRODUCT_BASED_COLLECTION_VIDEO>() }

        // The current videos didn't change - nothing to do
        if (currentVideosTokensSet == newVideoTokensSet) return currentActiveVideos

        val tokensForVideosToAdd = newVideoTokensSet - currentVideosTokensSet
        val tokensForVideosToRemove = currentVideosTokensSet - newVideoTokensSet

        val videoResult = mutableListOf<DbProductBasedCollectionVideo>()

        for (currentVideo in currentActiveVideos) {
            if (tokensForVideosToRemove.contains(currentVideo.token)) {
                currentVideo.state = ProductBasedCollectionVideo.State.DELETED
                session.update(currentVideo)
            } else {
                videoResult.add(currentVideo)
            }
        }

        val videosToAdd = ProductBasedCollectionVideoQueries.getVideosToBeAssignedToProductBasedCollection(
            session = session,
            productBasedCollectionVideoTokens = tokensForVideosToAdd,
            brandToken = dbProductBasedCollection.brand.token,
            validStates = brandPortalCollectionVideoStates,
        )
        if (videosToAdd.size != tokensForVideosToAdd.size) {
            throw ProductBasedCollectionValidationException(type = Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO)
        }

        for (newDbProductBasedCollectionVideo in videosToAdd) {
            newDbProductBasedCollectionVideo.productBasedCollection = dbProductBasedCollection
            newDbProductBasedCollectionVideo.associatedAt = clock.currentDateTime()
            session.update(newDbProductBasedCollectionVideo)
            videoResult.add(newDbProductBasedCollectionVideo)
        }

        return videoResult
    }

    fun fetchActiveVideosForProductBasedCollection(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ): List<DbProductBasedCollectionVideo> {
        return ProductBasedCollectionVideoQueries.getVideosForProductBasedCollectionByStates(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            states = brandPortalCollectionVideoStates,
        )
    }

    companion object {
        const val MAX_AMOUNT_OF_VIDEOS_PER_COLLECTION = 1
    }
}

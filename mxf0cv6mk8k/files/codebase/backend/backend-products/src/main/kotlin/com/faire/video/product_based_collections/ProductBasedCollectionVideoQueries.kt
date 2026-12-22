package com.faire.video.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_VIDEO
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product_based_collections.DbProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionVideo

@TagProductArea(ProductArea.APPAREL_COLLECTIONS)
object ProductBasedCollectionVideoQueries :
    EntityWithTokenQueries<DbProductBasedCollectionVideo, PRODUCT_BASED_COLLECTION_VIDEO>(
        DbProductBasedCollectionVideo::class.java,
    ) {
    fun getVideosForProductBasedCollectionByStates(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
        states: List<ProductBasedCollectionVideo.State>,
        maxResults: Int? = null,
    ): List<DbProductBasedCollectionVideo> {
        val criteria = session.createYawnCriteria(DbProductBasedCollectionVideoTable) { videos ->
            addEq(videos.productBasedCollection, dbProductBasedCollection.id)
            addIn(videos.state, states)
            orderDesc(videos.associatedAt)
        }
        if (maxResults != null) {
            criteria.maxResults(maxResults)
        }
        return criteria.list()
    }

    fun getVideosToBeAssignedToProductBasedCollection(
        session: ReadSession,
        productBasedCollectionVideoTokens: Collection<Token<PRODUCT_BASED_COLLECTION_VIDEO>>,
        brandToken: Token<BRAND>,
        validStates: Collection<ProductBasedCollectionVideo.State>,
    ): List<DbProductBasedCollectionVideo> {
        return session.createYawnCriteria(DbProductBasedCollectionVideoTable) { videos ->
            val brands = join(videos.brand)
            addEq(brands.token, brandToken)
            addIn(videos.token, productBasedCollectionVideoTokens)
            addIn(videos.state, validStates)
            addIsNull(videos.productBasedCollection.foreignKey)
        }.list()
    }

    fun findOwningBrandUsingVideoToken(session: ReadSession, videoToken: Token<VIDEO>): Token<BRAND>? {
        return session.createYawnProjectedCriteria(DbProductBasedCollectionVideoTable) { videos ->
            val videoEntities = join(videos.video)
            val brands = join(videos.brand)
            addEq(videoEntities.token, videoToken)
            project(brands.token)
        }.distinct().uniqueResult()
    }

    fun findAllUsingVideoToken(session: ReadSession, videoToken: Token<VIDEO>): List<DbProductBasedCollectionVideo> {
        return session.createYawnCriteria(DbProductBasedCollectionVideoTable) { videos ->
            val videoEntities = join(videos.video)
            addEq(videoEntities.token, videoToken)
        }.list()
    }
}

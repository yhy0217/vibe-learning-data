package com.faire.recommendations.search_terms

import com.faire.common.toToken
import com.faire.layout.persistence.LayoutImageQueries
import com.faire.persistence.ReadSession
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutImageQueriesProvider @Inject protected constructor() :
    ImageQueriesProvider {
    override fun findByTokens(session: ReadSession, tokens: Collection<String>): List<Image> {
        return LayoutImageQueries.findByTokens(session, tokens.map { it.toToken() })
            .map { it.toWire() }
    }

    override fun getRandomDefaultSquareImage(session: ReadSession): Image {
        return LayoutImageQueries.getRandomDefaultSquareImage(session)
            .toWire()
    }
}

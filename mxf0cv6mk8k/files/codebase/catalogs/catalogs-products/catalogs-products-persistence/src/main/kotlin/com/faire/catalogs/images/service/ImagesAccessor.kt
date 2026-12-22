package com.faire.catalogs.images.service

import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ImagesAccessor @Inject constructor() {
    fun findImages(session: ReadSession, imageTokens: Collection<Token<IMAGE>>): List<DbCatalogImage> {
        return ImageQueries.findByTokens(session, imageTokens)
    }

    fun filterExistingImages(session: ReadSession, imageTokens: Collection<Token<IMAGE>>): Set<Token<IMAGE>> {
        return ImageQueries.filterExistingTokens(session, imageTokens)
    }
}

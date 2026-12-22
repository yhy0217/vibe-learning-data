package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImageTable
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import okhttp3.HttpUrl

object ImageQueries : EntityWithTokenQueries<DbCatalogImage, IMAGE>(DbCatalogImage::class.java) {
    fun singleByUrlForOwnerTokensOrNull(
        session: ReadSession,
        url: HttpUrl,
        ownerUserTokens: Set<Token<USER>>,
    ): DbCatalogImage? {
        if (ownerUserTokens.isEmpty()) return null
        return session.createYawnCriteria(DbCatalogImageTable) { images ->
            addEq(images.url, url.toString())
            addIn(images.ownerUserToken, ownerUserTokens)
        }.first()
    }
}

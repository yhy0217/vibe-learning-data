package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.hibernate.sql.JoinType

internal object ImageQueries : EntityWithTokenQueries<DbImage, IMAGE>(DbImage::class.java) {
    fun findByTokensWithTags(session: ReadSession, tokens: Collection<Token<IMAGE>>): List<DbImage> {
        return session.createYawnCriteria(DbImageTable) { image ->
            addIn(image.token, tokens)
            join(image.tags, JoinType.LEFT_OUTER_JOIN) // eager load
        }.list()
    }
}

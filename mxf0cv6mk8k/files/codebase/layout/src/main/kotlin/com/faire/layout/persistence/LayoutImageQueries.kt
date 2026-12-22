package com.faire.layout.persistence

import com.faire.common.TokenType.IMAGE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object LayoutImageQueries : EntityWithTokenQueries<DbLayoutImage, IMAGE>(DbLayoutImage::class.java) {
    fun getRandomDefaultSquareImage(session: ReadSession): DbLayoutImage {
        return session.createYawnCriteria(DbLayoutImageTable) { row ->
            addEq(row.width, row.height)
        }.maxResults(1)
            .uniqueResult() ?: throw IllegalStateException("No square image in DB.")
    }
}

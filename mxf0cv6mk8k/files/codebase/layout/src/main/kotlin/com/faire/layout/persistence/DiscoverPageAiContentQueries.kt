package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.languages.Language

object DiscoverPageAiContentQueries {
    fun getDiscoverPageAiContent(
        session: ReadSession,
        term: String,
        country: Country,
        language: Language,
    ): DbDiscoverPageAiContent? {
        return session.createYawnCriteria(DbDiscoverPageAiContentTable) { row ->
            addEq(row.term, term)
            addEq(row.country, country)
            addEq(row.language, language)
        }.uniqueResult()
    }
}

package com.faire.seo.category_meta_tags

import com.faire.common.Token
import com.faire.common.TokenType.SEO_CATEGORY_OVERRIDES
import com.faire.common.getAllIfPresent
import com.faire.common.mapToSet
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.seo.DbSeoCategoryOverride
import com.faire.seo.DbSeoCategoryOverrideTable
import com.faire.seo.DbSeoCategoryOverride_DbLocalizedDataTable

internal object SeoCategoryOverrideQueries {
    fun listAllByNavigationPath(
        session: ReadSession,
        navigationPaths: Set<String>,
    ): List<DbSeoCategoryOverride> {
        return session.createYawnCriteria(DbSeoCategoryOverrideTable) { seoCategoryOverrides ->
            addIn(seoCategoryOverrides.navigationPath, navigationPaths)
            addEq(seoCategoryOverrides.deleted, false)
        }.list()
    }

    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        keys: Set<Pair<Token<SEO_CATEGORY_OVERRIDES>, LocaleKey>>,
    ): Map<Pair<Token<SEO_CATEGORY_OVERRIDES>, LocaleKey>, DbSeoCategoryOverride.DbLocalizedData> {
        val entities = session.createYawnCriteria(DbSeoCategoryOverride_DbLocalizedDataTable) { localizedData ->
            addIn(localizedData.cid.seoCategoryOverrideToken, keys.mapToSet { it.first })
            addIn(localizedData.cid.localeId, keys.mapToSet { it.second })
        }.list()

        return entities.associateBy { it.cid.seoCategoryOverrideToken to it.cid.localeId }
            .getAllIfPresent(keys)
    }
}

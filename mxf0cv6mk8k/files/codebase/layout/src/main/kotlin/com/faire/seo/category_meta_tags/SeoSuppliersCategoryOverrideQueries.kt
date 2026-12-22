package com.faire.seo.category_meta_tags

import com.faire.common.Token
import com.faire.common.TokenType.SEO_SUPPLIER_OVERRIDES
import com.faire.common.getAllIfPresent
import com.faire.common.mapToSet
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.seo.DbSeoSuppliersCategoryOverride
import com.faire.seo.DbSeoSuppliersCategoryOverrideTable
import com.faire.seo.DbSeoSuppliersCategoryOverride_DbLocalizedDataTable

internal object SeoSuppliersCategoryOverrideQueries {
    fun listByCategoryPathIdentifiers(
        session: ReadSession,
        categoryPathIdentifiers: Set<String>,
    ): List<DbSeoSuppliersCategoryOverride> {
        return session.createYawnCriteria(DbSeoSuppliersCategoryOverrideTable) { overrides ->
            addIn(overrides.categoryPathIdentifier, categoryPathIdentifiers)
            addEq(overrides.deleted, false)
        }.list()
    }

    fun findLocalizedDataByTokenAndLocaleOrNull(
        session: ReadSession,
        keys: Set<Pair<Token<SEO_SUPPLIER_OVERRIDES>, LocaleKey>>,
    ): Map<Pair<Token<SEO_SUPPLIER_OVERRIDES>, LocaleKey>, DbSeoSuppliersCategoryOverride.DbLocalizedData> {
        val entities = session.createYawnCriteria(DbSeoSuppliersCategoryOverride_DbLocalizedDataTable) { localizedData ->
            addIn(localizedData.cid.seoSuppliersCategoryOverrideToken, keys.mapToSet { it.first })
            addIn(localizedData.cid.localeId, keys.mapToSet { it.second })
        }.list()

        return entities.associateBy { it.cid.seoSuppliersCategoryOverrideToken to it.cid.localeId }
            .getAllIfPresent(keys)
    }
}

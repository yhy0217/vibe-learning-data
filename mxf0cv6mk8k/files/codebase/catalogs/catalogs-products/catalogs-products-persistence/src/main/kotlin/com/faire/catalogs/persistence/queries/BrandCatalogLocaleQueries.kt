package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbBrandCatalogLocale
import com.faire.catalogs.persistence.replicated.entities.DbBrandCatalogLocaleTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object BrandCatalogLocaleQueries {
    fun getBrandCatalogLocaleOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        locale: LocaleKey,
    ): DbBrandCatalogLocale? {
        return session.createYawnCriteria(DbBrandCatalogLocaleTable) { brandCatalogLocale ->
            addEq(brandCatalogLocale.brandToken, brandToken)
            addEq(brandCatalogLocale.locale, locale)
        }.uniqueResult()
    }

    fun getActiveBrandCatalogLocales(session: ReadSession, brandToken: Token<BRAND>): Set<LocaleKey> {
        return session.createYawnProjectedCriteria(DbBrandCatalogLocaleTable) { brandCatalogLocale ->
            addEq(brandCatalogLocale.brandToken, brandToken)
            addEq(brandCatalogLocale.active, true)
            project(brandCatalogLocale.locale)
        }.set()
    }
}

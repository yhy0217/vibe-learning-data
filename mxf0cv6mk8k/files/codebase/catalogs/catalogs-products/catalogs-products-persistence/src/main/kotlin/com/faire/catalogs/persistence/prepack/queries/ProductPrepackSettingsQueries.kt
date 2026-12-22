package com.faire.catalogs.persistence.prepack.queries

import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettings
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettingsTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductPrepackSettingsQueries {

    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductPrepackSettings? {
        return session.createYawnCriteria(DbCatalogProductPrepackSettingsTable) { settings ->
            addEq(settings.productToken, productToken)
        }.uniqueResult()
    }
}

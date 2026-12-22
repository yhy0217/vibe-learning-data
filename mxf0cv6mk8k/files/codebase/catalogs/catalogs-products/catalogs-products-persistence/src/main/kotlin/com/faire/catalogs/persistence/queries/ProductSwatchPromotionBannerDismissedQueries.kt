package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductSwatchPromotionBannerDismissed
import com.faire.catalogs.persistence.entities.DbCatalogProductSwatchPromotionBannerDismissedTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductSwatchPromotionBannerDismissedQueries {

    fun getByProductTokenOrNull(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductSwatchPromotionBannerDismissed? {
        return session.createYawnCriteria(DbCatalogProductSwatchPromotionBannerDismissedTable) { dismissed ->
            addEq(dismissed.productToken, productToken)
        }.uniqueResult()
    }

    fun dismissed(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return session.createYawnCriteria(DbCatalogProductSwatchPromotionBannerDismissedTable) { dismissed ->
            addEq(dismissed.productToken, productToken)
        }.exists()
    }
}

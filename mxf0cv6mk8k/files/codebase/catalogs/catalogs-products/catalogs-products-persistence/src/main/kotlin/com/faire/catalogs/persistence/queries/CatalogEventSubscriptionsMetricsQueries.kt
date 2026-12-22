package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogEventSubscriptionsMetrics
import com.faire.catalogs.persistence.entities.DbCatalogEventSubscriptionsMetricsTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object CatalogEventSubscriptionsMetricsQueries {

    fun getMetricsByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<TokenType.PRODUCT_OPTION>,
    ): DbCatalogEventSubscriptionsMetrics? {
        return session.createYawnCriteria(DbCatalogEventSubscriptionsMetricsTable) { catalogEventSubscriptionsMetrics ->
            addEq(catalogEventSubscriptionsMetrics.productOptionToken, productOptionToken)
        }.uniqueResult()
    }
}

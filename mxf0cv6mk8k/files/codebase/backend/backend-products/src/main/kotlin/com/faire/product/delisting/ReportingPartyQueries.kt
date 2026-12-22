// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.common.TokenType.PRODUCT_DELISTING_REPORTING_PARTY
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.safety.DbBackendAdminProductDelistingReportingParty
import com.faire.product.safety.DbBackendAdminProductDelistingReportingPartyTable
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PaginationResult
import com.faire.yawn.query.YawnQueryOrder
import org.hibernate.criterion.MatchMode

internal object ReportingPartyQueries :
    EntityWithTokenQueries<DbBackendAdminProductDelistingReportingParty, PRODUCT_DELISTING_REPORTING_PARTY>(
        DbBackendAdminProductDelistingReportingParty::class.java,
    ) {
    fun findReportingPartiesByPartialName(
        session: ReadSession,
        partialName: String,
        page: Page,
    ): PaginationResult<DbBackendAdminProductDelistingReportingParty> {
        return session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { reportingParty ->
            // TODO(jack): Filtering reporting parties using MatchMode.ANYWHERE can become inefficient for large
            // reporting party sizes and will need to be optimized if users feel that reporting party search
            // takes too long. Matching by prefix only can speed up the query but reduces the quality of search
            // results. e.g. searching for "Disney" will not return "The Walt Disney Company" when using prefix
            // search method.
            addILike(reportingParty.name, partialName, MatchMode.ANYWHERE)
        }.listPaginatedWithTotalResults(
            page = page,
            orders = listOf(
                { YawnQueryOrder.asc(name) },
            ),
            uniqueColumn = { token },
        )
    }

    fun getReportingPartyByExactName(
        session: ReadSession,
        name: String,
    ): DbBackendAdminProductDelistingReportingParty? {
        return session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { reportingParty ->
            addEq(reportingParty.name, name)
        }.uniqueResult()
    }
}

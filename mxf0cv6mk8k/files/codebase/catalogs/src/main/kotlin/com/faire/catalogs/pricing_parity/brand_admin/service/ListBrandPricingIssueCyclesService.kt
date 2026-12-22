package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppealsLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.admin.ListBrandPricingIssueCyclesResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Lists a brand's pricing issue cycles for the admin tab, open, closed and invalidated, newest window first. A null
 * [programs] filter lists every program, and an empty one lists none. Each row is built by [PricingIssueCycleBuilder],
 * which counts the cycle's issues in SQL.
 *
 * Loads the brand's appeals once with [BrandCycleAppealsLoader], then reads the cycles from the primary in a separate
 * transaction, with no RPC.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListBrandPricingIssueCyclesService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val brandCycleAppealsLoader: BrandCycleAppealsLoader,
) {
    fun list(
        brandToken: Token<BRAND>,
        programs: Set<PricingProgram>?,
        pageNumber: Int,
        pageSize: Int,
    ): ListBrandPricingIssueCyclesResponse {
        if (programs?.isEmpty() == true) {
            return ListBrandPricingIssueCyclesResponse(
                paginationData = QueryResultWithTotalCount.empty<Any>()
                    .createPaginationData(pageNumber.toLong(), pageSize.toLong()),
                cycles = listOf(),
            )
        }
        val appeals = brandCycleAppealsLoader.load(brandToken)
        val now = clock.currentDateTime()
        return transactor.callPrimaryReadOnly { session ->
            val page = BrandPricingIssueCycleQueries.findPageByBrandToken(
                session = session,
                brandToken = brandToken,
                programs = programs.orEmpty(),
                pageNumber = pageNumber,
                pageSize = pageSize,
            )
            ListBrandPricingIssueCyclesResponse(
                paginationData = page.createPaginationData(pageNumber.toLong(), pageSize.toLong()),
                cycles = page.results.map { dbCycle -> PricingIssueCycleBuilder.build(session, dbCycle, appeals, now) },
            )
        }
    }
}

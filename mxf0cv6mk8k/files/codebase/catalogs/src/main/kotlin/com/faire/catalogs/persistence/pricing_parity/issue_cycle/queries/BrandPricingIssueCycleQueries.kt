package com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycleTable
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

private const val BRAND_IN_CHUNK_SIZE = 500

@TagProductArea(ProductArea.PRICING_PARITY)
object BrandPricingIssueCycleQueries :
    EntityWithTokenQueries<DbBrandPricingIssueCycle, BRAND_PRICING_ISSUE_CYCLE>(
        DbBrandPricingIssueCycle::class.java,
    ) {

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbBrandPricingIssueCycle> {
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            orderDesc(cycles.windowStart)
            orderDesc(cycles.token)
        }.maxResults(maxResults).list()
    }

    /** A page of the brand's cycles, newest window first. An empty [programs] set matches every program. */
    fun findPageByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        programs: Set<PricingProgram>,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbBrandPricingIssueCycle> {
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            if (programs.isNotEmpty()) addIn(cycles.program, programs)
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf(
                { YawnQueryOrder.desc(windowStart) },
                { YawnQueryOrder.desc(token) },
            ),
            uniqueColumn = { token },
        )
    }

    fun findRefreshHistoryByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<RefreshHistoryRow> {
        return session.createYawnProjectedCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            orderDesc(cycles.windowStart)
            orderDesc(cycles.token)
            project(
                BrandPricingIssueCycleQueries_RefreshHistoryRowProjection.create(
                    program = cycles.program,
                    windowStart = cycles.windowStart,
                    windowEnd = cycles.windowEnd,
                    countAsViolation = cycles.countAsViolation,
                    sourceAuditToken = cycles.sourceAuditToken,
                    firstCaptureAt = cycles.firstCaptureAt,
                    actionDeadlineAt = cycles.actionDeadlineAt,
                    metadata = cycles.metadata,
                ),
            )
        }.maxResults(maxResults).list()
    }

    @YawnProjection
    data class RefreshHistoryRow(
        val program: PricingProgram,
        val windowStart: DateTime,
        val windowEnd: DateTime?,
        val countAsViolation: Boolean,
        val sourceAuditToken: String?,
        val firstCaptureAt: DateTime?,
        val actionDeadlineAt: DateTime?,
        val metadata: BrandPricingIssueCycleMetadata,
    )

    fun findOpenByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandPricingIssueCycle? {
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            addIsNull(cycles.windowEnd)
        }.uniqueResult()
    }

    fun findOpenByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<DbBrandPricingIssueCycle> {
        return brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
                addIn(cycles.brandToken, chunk)
                addIsNull(cycles.windowEnd)
            }.list()
        }
    }

    fun doPaginatedOpenCycleRows(
        session: ReadSession,
        pageSize: Int,
        action: (List<OpenCycleRow>) -> Unit,
    ) {
        session.createYawnProjectedCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addIsNull(cycles.windowEnd)
            project(
                BrandPricingIssueCycleQueries_OpenCycleRowProjection.create(
                    token = cycles.token,
                    metadata = cycles.metadata,
                ),
            )
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf(
                { YawnQueryOrder.asc(brandToken) },
            ),
        ) { page ->
            action(page)
        }
    }

    @YawnProjection
    data class OpenCycleRow(
        val token: Token<BRAND_PRICING_ISSUE_CYCLE>,
        val metadata: BrandPricingIssueCycleMetadata,
    )

    fun findOpenWindowStartsWithActionDeadlineByProgram(
        session: ReadSession,
        program: PricingProgram,
    ): List<OpenCycleWindowStartRow> {
        return session.createYawnProjectedCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.program, program)
            addIsNull(cycles.windowEnd)
            addIsNotNull(cycles.actionDeadlineAt)
            project(
                BrandPricingIssueCycleQueries_OpenCycleWindowStartRowProjection.create(
                    brandToken = cycles.brandToken,
                    windowStart = cycles.windowStart,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class OpenCycleWindowStartRow(
        val brandToken: Token<BRAND>,
        val windowStart: DateTime,
    )

    fun existsByBrandProgramAndWindowStart(
        session: ReadSession,
        brandToken: Token<BRAND>,
        program: PricingProgram,
        windowStart: DateTime,
    ): Boolean {
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            addEq(cycles.program, program)
            addEq(cycles.windowStart, windowStart)
        }.rowCount() > 0L
    }

    fun findByBrandTokenAndPrograms(
        session: ReadSession,
        brandToken: Token<BRAND>,
        programs: Collection<PricingProgram>,
        maxResults: Int,
    ): List<DbBrandPricingIssueCycle> {
        if (programs.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            addIn(cycles.program, programs)
            orderDesc(cycles.windowStart)
            orderDesc(cycles.token)
        }.maxResults(maxResults).list()
    }

    fun findWithCooldownByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        cooldownStartsOnOrAfter: DateTime,
    ): List<DbBrandPricingIssueCycle> {
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addEq(cycles.brandToken, brandToken)
            add(
                YawnRestrictions.or(
                    YawnRestrictions.isNull(cycles.windowEnd),
                    YawnRestrictions.ge(cycles.cooldownStartsAt, cooldownStartsOnOrAfter),
                ),
            )
        }.list()
    }
}

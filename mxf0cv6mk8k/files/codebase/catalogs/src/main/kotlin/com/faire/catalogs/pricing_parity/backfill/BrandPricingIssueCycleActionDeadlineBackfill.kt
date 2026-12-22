package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycleTable
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.ActionDeadlineStamp
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private val ENFORCEMENT_PROGRAMS = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-01-13")
internal class BrandPricingIssueCycleActionDeadlineBackfill @Inject constructor(
    private val cycleService: BrandPricingIssuesCycleService,
) : YawnExposedEntityParametrizedBackfill<
    DbBrandPricingIssueCycle,
    BRAND_PRICING_ISSUE_CYCLE,
    BrandPricingIssueCycleActionDeadlineBackfill.Params,
    >() {

    override fun backfill(
        session: WriteSession,
        entity: DbBrandPricingIssueCycle,
        dryRun: Boolean,
    ) = Unit

    override fun backfill(
        session: WriteSession,
        entity: DbBrandPricingIssueCycle,
        dryRun: Boolean,
        parameters: Params,
    ) {
        val stamp = cycleService.stampActionDeadline(session, entity, dryRun)
        if (stamp != ActionDeadlineStamp.STAMPED) {
            logger.info(
                "BrandPricingIssueCycleActionDeadlineBackfill: skipped cycle",
                CustomLogDetails.metadata(
                    "brandToken" to entity.brandToken,
                    "cycleToken" to entity.token,
                    "program" to entity.program,
                    "outcome" to stamp,
                    "dryRun" to dryRun,
                ),
            )
        }
    }

    override fun criteria(
        session: ReadSession,
        parameters: Params,
    ): EntityYawnQueryBuilder<DbBrandPricingIssueCycle, *> {
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            addIsNull(cycles.windowEnd)
            addIn(cycles.program, ENFORCEMENT_PROGRAMS)
            addIsNull(cycles.actionDeadlineAt)
            if (parameters.parsedBrandTokens.isNotEmpty()) {
                addIn(cycles.brandToken, parameters.parsedBrandTokens)
            }
        }
    }

    data class Params(
        @Description("Optional comma-separated brand tokens to restrict to; empty fills every open MSRP and Amazon enforcement cycle")
        val brandTokens: String = "",
    ) {
        val parsedBrandTokens: Set<Token<BRAND>> by lazy {
            brandTokens
                .split(",")
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapToSet { it.toValidatedToken<BRAND>() }
        }
    }
}

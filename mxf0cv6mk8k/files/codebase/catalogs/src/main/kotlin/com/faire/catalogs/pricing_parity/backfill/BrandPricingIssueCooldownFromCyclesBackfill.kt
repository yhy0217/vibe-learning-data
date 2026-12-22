package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycleTable
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownCalculator
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.CooldownExpirationChange
import com.faire.catalogs.pricing_parity.cooldown.service.CooldownRestoreOutcome
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-06-01")
@Description(
    "Replays cycle rows into brand_pricing_issue_cooldowns, only extending expirations. " +
        "Re-adds cooldowns removed with revokeExemption while their cycles' windows are still running, " +
        "so narrow full reruns with brandTokens or the cycleCreated window.",
)
internal class BrandPricingIssueCooldownFromCyclesBackfill @Inject constructor(
    private val clock: Clock,
    private val cooldownService: BrandPricingIssueCooldownService,
    private val transactor: Transactor,
) : YawnExposedEntityParametrizedBackfill<
    DbBrandPricingIssueCycle,
    BRAND_PRICING_ISSUE_CYCLE,
    BrandPricingIssueCooldownFromCyclesBackfill.Params,
    >() {

    override fun runBatch(keys: List<Token<BRAND_PRICING_ISSUE_CYCLE>>, config: BackfillConfig<Params>) {
        val now = clock.currentDateTime()
        val (outcomes, changedBrandTokens) = transactor.callPrimary { session ->
            session.setReadOnly(config.dryRun)
            val cycles = BrandPricingIssueCycleQueries.findByTokens(session, keys)
            val restores = cooldownService.restoreFromCycles(session, cycles, now, config.dryRun)
            val changedBrandTokens = mutableSetOf<Token<BRAND>>()
            for (cycle in cycles) {
                val restore = restores.getValue(cycle.token)
                if (restore.outcome != CooldownRestoreOutcome.ADDED) continue
                changedBrandTokens += cycle.brandToken
                logger.info(
                    "cooldown_restored_from_cycle",
                    CustomLogDetails.metadata(
                        "brandToken" to cycle.brandToken.id,
                        "cycleToken" to cycle.token.id,
                        "cycleProgram" to cycle.program.name,
                        "cycleOpen" to (cycle.windowEnd == null),
                        "dryRun" to config.dryRun,
                        "changes" to restore.changes.toLogValue(),
                    ),
                )
            }
            session.setReadOnly(false)
            restores.values.map { it.outcome } to changedBrandTokens
        }

        logger.info(
            "BrandPricingIssueCooldownFromCyclesBackfill: batch completed",
            CustomLogDetails.metadata(
                mapOf(
                    "dryRun" to config.dryRun,
                    "cycles" to outcomes.size,
                    "changedBrands" to changedBrandTokens.size,
                ) + outcomes.groupingBy { it.name }.eachCount(),
            ),
        )
    }

    override fun backfill(
        session: WriteSession,
        entity: DbBrandPricingIssueCycle,
        dryRun: Boolean,
    ) = Unit

    override fun criteria(
        session: ReadSession,
        parameters: Params,
    ): EntityYawnQueryBuilder<DbBrandPricingIssueCycle, *> {
        val cooldownStartsOnOrAfter = parameters.parsedCooldownStartsOnOrAfter
            ?: BrandPricingIssueCooldownCalculator.earliestUnexpiredCooldownStart(clock.currentDateTime())
        return session.createYawnCriteria(DbBrandPricingIssueCycleTable) { cycles ->
            if (parameters.parsedBrandTokens.isNotEmpty()) {
                addIn(cycles.brandToken, parameters.parsedBrandTokens)
            }
            if (parameters.parsedPrograms.isNotEmpty()) {
                addIn(cycles.program, parameters.parsedPrograms)
            }
            parameters.parsedCycleCreatedOnOrAfter?.let { addGe(cycles.createdAt, it) }
            parameters.parsedCycleCreatedBefore?.let { addLt(cycles.createdAt, it) }
            val closedCycleCooldown = YawnRestrictions.and(
                listOfNotNull(
                    YawnRestrictions.isNotNull(cycles.windowEnd),
                    YawnRestrictions.ge(cycles.cooldownStartsAt, cooldownStartsOnOrAfter),
                    parameters.parsedCooldownStartsBefore?.let { YawnRestrictions.lt(cycles.cooldownStartsAt, it) },
                ),
            )
            if (parameters.includeOpenCycleBlocks) {
                add(YawnRestrictions.or(closedCycleCooldown, YawnRestrictions.isNull(cycles.windowEnd)))
            } else {
                add(closedCycleCooldown)
            }
        }
    }

    private fun Map<PricingProgram, CooldownExpirationChange>.toLogValue(): Map<String, String> =
        entries
            .sortedBy { it.key }
            .associate { (program, change) -> program.name to "${change.from} -> ${change.to}" }

    data class Params(
        @Description("Optional comma-separated brand tokens to restrict to")
        val brandTokens: String = "",
        @Description("Optional comma-separated cycle programs to restrict to, e.g. WSP_ENFORCEMENT,MSRP_ENFORCEMENT")
        val programs: String = "",
        @Description("Optional inclusive ISO-8601 lower bound on cooldown_starts_at; defaults to 90 days before the run")
        val cooldownStartsOnOrAfter: String? = null,
        @Description("Optional exclusive ISO-8601 upper bound on cooldown_starts_at")
        val cooldownStartsBefore: String? = null,
        @Description("Also restore the open-cycle block of every open cycle")
        val includeOpenCycleBlocks: Boolean = true,
        @Description("Optional inclusive ISO-8601 lower bound on the cycle row's created_at, to target one cycle load")
        val cycleCreatedOnOrAfter: String? = null,
        @Description("Optional exclusive ISO-8601 upper bound on the cycle row's created_at")
        val cycleCreatedBefore: String? = null,
    ) {
        val parsedBrandTokens: Set<Token<BRAND>> by lazy {
            brandTokens.splitParam().mapToSet { it.toValidatedToken<BRAND>() }
        }

        val parsedPrograms: Set<PricingProgram> by lazy {
            programs.splitParam().mapToSet(PricingProgram::valueOf)
        }

        val parsedCooldownStartsOnOrAfter: DateTime? by lazy {
            cooldownStartsOnOrAfter?.takeIf { it.isNotBlank() }?.let(DateTime::parse)
        }

        val parsedCooldownStartsBefore: DateTime? by lazy {
            cooldownStartsBefore?.takeIf { it.isNotBlank() }?.let(DateTime::parse)
        }

        val parsedCycleCreatedOnOrAfter: DateTime? by lazy {
            cycleCreatedOnOrAfter?.takeIf { it.isNotBlank() }?.let(DateTime::parse)
        }

        val parsedCycleCreatedBefore: DateTime? by lazy {
            cycleCreatedBefore?.takeIf { it.isNotBlank() }?.let(DateTime::parse)
        }

        private fun String.splitParam(): Sequence<String> =
            split(",").asSequence().map { it.trim() }.filter { it.isNotEmpty() }
    }
}

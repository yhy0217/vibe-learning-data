package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries.BrandPricingIssueDeadlineExtensionQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.mapToSet
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private val MSRP_PROGRAMS: Set<PricingProgram> = setOf(
    MSRP_ENFORCEMENT,
    AMAZON_ENFORCEMENT,
    OVERPRICE_REMEDIATION,
    UNDERPRICE_REMEDIATION,
)
private const val MAX_CYCLES_PER_BRAND = 5_000

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2026-10-21")
internal class BrandPricingIssueCycleCsvBackfill @Inject constructor(
    private val clock: Clock,
    private val env: Env,
    private val cycleFactory: DbBrandPricingIssueCycle.Factory,
    private val transactor: Transactor,
) : S3DatasourceBackfill<String, BrandPricingIssueCycleCsvBackfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String = S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String = config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        when (config.parameters.parsedOperationType()) {
            BrandPricingIssueCycleCsvBackfillOperationType.CLEAR_MSRP_CYCLES -> clearMsrpCycles(records, config)
            BrandPricingIssueCycleCsvBackfillOperationType.INSERT_CYCLES -> insertCycles(records, config)
        }
    }

    private fun clearMsrpCycles(records: List<String>, config: BackfillConfig<Parameters>) {
        val seenTokens = mutableSetOf<Token<BRAND_PRICING_ISSUE_CYCLE>>()
        val cycleTokens = buildList {
            for (record in records) {
                val cycleToken = BrandPricingIssueCycleCsvReader.parseCycleTokenLine(record) ?: continue
                if (seenTokens.add(cycleToken)) {
                    add(cycleToken)
                }
            }
        }

        if (cycleTokens.isEmpty()) {
            logClearMsrpCyclesBatchCompleted(
                dryRun = config.dryRun,
                requestedTokens = 0,
                foundTokens = 0,
                deleted = 0,
                refusedNonMsrp = 0,
                refusedExtended = 0,
                refusedOpen = 0,
            )
            return
        }

        transactor.callPrimary { session ->
            val dbCycles = BrandPricingIssueCycleQueries.findByTokens(session, cycleTokens)
            val foundTokens = dbCycles.mapToSet { it.token }
            for (cycleToken in cycleTokens - foundTokens) {
                logger.warn(
                    "BrandPricingIssueCycleCsvBackfill: requested cycle token not found",
                    CustomLogDetails.metadata("cycleToken" to cycleToken),
                )
            }

            val (msrpCycles, refusedNonMsrpCycles) = dbCycles.partition { it.program in MSRP_PROGRAMS }
            for (dbCycle in refusedNonMsrpCycles) {
                logRefusedDelete("refusing to delete non-MSRP cycle", dbCycle.token, dbCycle.program)
            }
            val extendedCycleTokens = BrandPricingIssueDeadlineExtensionQueries.findCycleTokensWithExtensions(
                session = session,
                cycleTokens = msrpCycles.map { it.token },
            )
            val (refusedExtendedCycles, unextendedCycles) = msrpCycles.partition { it.token in extendedCycleTokens }
            for (dbCycle in refusedExtendedCycles) {
                logRefusedDelete("refusing to delete extended cycle", dbCycle.token, dbCycle.program)
            }
            val (refusedOpenCycles, deletableCycles) = unextendedCycles.partition {
                it.windowEnd == null && !config.parameters.allowClearOpenCycles
            }
            for (dbCycle in refusedOpenCycles) {
                logRefusedDelete("refusing to delete open cycle", dbCycle.token, dbCycle.program)
            }
            if (!config.dryRun) {
                for (deletableCycle in deletableCycles) { session.delete(deletableCycle) }
            }

            logClearMsrpCyclesBatchCompleted(
                dryRun = config.dryRun,
                requestedTokens = cycleTokens.size,
                foundTokens = foundTokens.size,
                deleted = deletableCycles.size,
                refusedNonMsrp = refusedNonMsrpCycles.size,
                refusedExtended = refusedExtendedCycles.size,
                refusedOpen = refusedOpenCycles.size,
            )
        }
    }

    private fun logRefusedDelete(
        reason: String,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        program: PricingProgram,
    ) {
        logger.warn(
            "BrandPricingIssueCycleCsvBackfill: $reason",
            CustomLogDetails.metadata(
                "cycleToken" to cycleToken,
                "program" to program,
            ),
        )
    }

    private fun logClearMsrpCyclesBatchCompleted(
        dryRun: Boolean,
        requestedTokens: Int,
        foundTokens: Int,
        deleted: Int,
        refusedNonMsrp: Int,
        refusedExtended: Int,
        refusedOpen: Int,
    ) {
        logger.info(
            "BrandPricingIssueCycleCsvBackfill: batch completed",
            CustomLogDetails.metadata(
                "operationType" to BrandPricingIssueCycleCsvBackfillOperationType.CLEAR_MSRP_CYCLES,
                "dryRun" to dryRun,
                "requestedTokens" to requestedTokens,
                "foundTokens" to foundTokens,
                "deleted" to deleted,
                "refusedNonMsrp" to refusedNonMsrp,
                "refusedExtended" to refusedExtended,
                "refusedOpen" to refusedOpen,
            ),
        )
    }

    private fun insertCycles(records: List<String>, config: BackfillConfig<Parameters>) {
        val dataRecords = mutableListOf<String>()
        for (record in records) {
            if (BrandPricingIssueCycleCsvReader.isHeaderLine(record)) {
                BrandPricingIssueCycleCsvReader.validateHeader(record)
            } else {
                dataRecords.add(record)
            }
        }

        val rows = dataRecords.mapNotNull { BrandPricingIssueCycleCsvReader.parse(it) }
        val outcomes = rows.groupBy { it.brandToken }.flatMap { (brandToken, brandRows) ->
            transactor.callPrimary { session ->
                insertCyclesForBrand(
                    session = session,
                    brandToken = brandToken,
                    brandRows = brandRows,
                    allowEarlierDeadlines = config.parameters.allowEarlierDeadlines,
                    dryRun = config.dryRun,
                )
            }
        }

        logger.info(
            "BrandPricingIssueCycleCsvBackfill: batch completed",
            CustomLogDetails.metadata(
                mapOf(
                    "operationType" to BrandPricingIssueCycleCsvBackfillOperationType.INSERT_CYCLES,
                    "dryRun" to config.dryRun,
                    "parsedRows" to rows.size,
                ) + outcomes.groupingBy { it.name }.eachCount(),
            ),
        )
    }

    private fun insertCyclesForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        brandRows: List<BrandPricingIssueCycleCsvRow>,
        allowEarlierDeadlines: Boolean,
        dryRun: Boolean,
    ): List<RowOutcome> {
        val programs = brandRows.mapToSet { it.program }
        val existingTokensByKey = BrandPricingIssueCycleQueries.findByBrandTokenAndPrograms(
            session = session,
            brandToken = brandToken,
            programs = programs,
            maxResults = MAX_CYCLES_PER_BRAND,
        ).associate { (it.program to it.windowStart) to it.token }
        val seenKeys = existingTokensByKey.keys.toMutableSet()
        val dbCyclesByToken = BrandPricingIssueCycleQueries
            .findByTokens(session, brandRows.mapNotNull { it.cycleToken })
            .associateBy { it.token }
        val extendedCycleTokens = BrandPricingIssueDeadlineExtensionQueries.findCycleTokensWithExtensions(
            session = session,
            cycleTokens = dbCyclesByToken.keys,
        )
        var hasOpenCycle = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken) != null
        val now = clock.currentDateTime()
        val (closedRows, openRows) = brandRows.partition { it.windowEnd != null }

        val outcomes = mutableListOf<RowOutcome>()
        for (row in closedRows + openRows) {
            val cycleToken = row.cycleToken
            if (cycleToken != null) {
                outcomes += updateCycle(
                    session = session,
                    dbCycle = dbCyclesByToken[cycleToken],
                    cycleToken = cycleToken,
                    hasExtensions = cycleToken in extendedCycleTokens,
                    allowEarlierDeadlines = allowEarlierDeadlines,
                    row = row,
                    dryRun = dryRun,
                )
                continue
            }

            val rowKey = row.program to row.windowStart
            if (!seenKeys.add(rowKey)) {
                logger.info(
                    "BrandPricingIssueCycleCsvBackfill: cycle already exists, skipping row",
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken,
                        "program" to row.program,
                        "windowStart" to row.windowStart,
                        "existingToken" to existingTokensByKey[rowKey]?.id.orEmpty(),
                    ),
                )
                outcomes += RowOutcome.SKIPPED_DUPLICATE
                continue
            }
            if (row.windowEnd == null && hasOpenCycle) {
                logger.warn(
                    "BrandPricingIssueCycleCsvBackfill: open cycle already exists, skipping row",
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken,
                        "program" to row.program,
                        "windowStart" to row.windowStart,
                    ),
                )
                outcomes += RowOutcome.SKIPPED_OPEN_CYCLE
                continue
            }

            if (row.windowEnd == null) {
                hasOpenCycle = true
            }
            outcomes += RowOutcome.INSERTED
            if (dryRun) continue

            cycleFactory.create(
                session = session,
                brandToken = row.brandToken,
                program = row.program,
                windowStart = row.windowStart,
                computedAt = now,
                firstIngestion = row.firstIngestion,
                lastIngestion = row.lastIngestion,
                firstCaptureAt = row.firstCaptureAt,
                lastCaptureAt = row.lastCaptureAt,
                windowEnd = row.windowEnd,
                closeReason = row.closeReason,
                cooldownStartsAt = row.cooldownStartsAt,
                actionDeadlineAt = row.actionDeadlineAt,
                countAsViolation = row.countAsViolation,
                metadata = BrandPricingIssueCycleMetadata(
                    audit = row.audit,
                    cooldownBlockExpiresAt = row.cooldownBlockExpiresAt,
                ),
            )
        }
        return outcomes
    }

    private fun updateCycle(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle?,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        hasExtensions: Boolean,
        allowEarlierDeadlines: Boolean,
        row: BrandPricingIssueCycleCsvRow,
        dryRun: Boolean,
    ): RowOutcome {
        if (dbCycle == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: cycle token not found, skipping row",
                CustomLogDetails.metadata("cycleToken" to cycleToken),
            )
            return RowOutcome.SKIPPED_TOKEN_NOT_FOUND
        }
        if (hasExtensions) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: cycle has deadline extensions, skipping row",
                CustomLogDetails.metadata("cycleToken" to cycleToken),
            )
            return RowOutcome.SKIPPED_HAS_EXTENSIONS
        }

        val currentDeadlineAt = dbCycle.actionDeadlineAt
        if (!allowEarlierDeadlines && isEarlierDeadline(currentDeadlineAt, row.actionDeadlineAt)) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: row moves the action deadline earlier, skipping row",
                CustomLogDetails.metadata(
                    "cycleToken" to cycleToken,
                    "currentDeadlineAt" to currentDeadlineAt?.toString().orEmpty(),
                    "requestedDeadlineAt" to row.actionDeadlineAt?.toString().orEmpty(),
                ),
            )
            return RowOutcome.SKIPPED_EARLIER_DEADLINE
        }

        if (!dryRun) {
            dbCycle.updateFromBackfill(
                session = session,
                windowEnd = row.windowEnd,
                closeReason = row.closeReason,
                cooldownStartsAt = row.cooldownStartsAt,
                actionDeadlineAt = row.actionDeadlineAt,
                countAsViolation = row.countAsViolation,
                firstIngestion = row.firstIngestion,
                lastIngestion = row.lastIngestion,
                firstCaptureAt = row.firstCaptureAt,
                lastCaptureAt = row.lastCaptureAt,
                audit = row.audit,
                cooldownBlockExpiresAt = row.cooldownBlockExpiresAt,
            )
        }
        return RowOutcome.UPDATED
    }

    private fun isEarlierDeadline(currentDeadlineAt: DateTime?, requestedDeadlineAt: DateTime?): Boolean {
        if (currentDeadlineAt == null) return false
        return requestedDeadlineAt == null || requestedDeadlineAt.isBefore(currentDeadlineAt)
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
        @Description(
            "CLEAR_MSRP_CYCLES to delete cycles listed in the file, INSERT_CYCLES to insert or update cycle rows",
        )
        val operationType: String,
        @Description("CLEAR_MSRP_CYCLES only: also delete open cycles, which are refused by default")
        val allowClearOpenCycles: Boolean = false,
        @Description("INSERT_CYCLES only: apply rows that clear or move an existing action deadline earlier")
        val allowEarlierDeadlines: Boolean = false,
    ) {
        fun parsedOperationType(): BrandPricingIssueCycleCsvBackfillOperationType =
            BrandPricingIssueCycleCsvBackfillOperationType.valueOf(operationType)
    }
}

internal enum class BrandPricingIssueCycleCsvBackfillOperationType {
    CLEAR_MSRP_CYCLES,
    INSERT_CYCLES,
}

private enum class RowOutcome {
    INSERTED,
    UPDATED,
    SKIPPED_DUPLICATE,
    SKIPPED_OPEN_CYCLE,
    SKIPPED_TOKEN_NOT_FOUND,
    SKIPPED_HAS_EXTENSIONS,
    SKIPPED_EARLIER_DEADLINE,
}

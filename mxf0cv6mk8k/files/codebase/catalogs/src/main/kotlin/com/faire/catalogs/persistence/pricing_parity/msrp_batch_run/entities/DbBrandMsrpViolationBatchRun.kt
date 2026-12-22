package com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

enum class MsrpBatchRunStatus {
    PROCESSED,
    READ_FAILED,
}

enum class MsrpBatchReadFailureReason {
    FILE_READ_FAILED,
    MALFORMED_JSON,
    READ_EXCEPTION,
    ROW_COUNT_MISMATCH,
    ISSUES_FOR_OTHER_BRANDS,
}

class MsrpBatchSkipCounts(counts: Map<String, Int> = mapOf()) : LinkedHashMap<String, Int>(counts)

sealed interface MsrpBatchRunOutcome {
    data class Processed(
        val skippedCountByReason: Map<String, Int>,
        val parseSkippedCountByReason: Map<String, Int>,
        val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
    ) : MsrpBatchRunOutcome

    data class ReadFailed(val reason: MsrpBatchReadFailureReason) : MsrpBatchRunOutcome

    data object Superseded : MsrpBatchRunOutcome
}

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Table(name = "brand_msrp_violation_batch_runs")
class DbBrandMsrpViolationBatchRun : DbTimestampedEntity {

    @javax.persistence.Id
    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBrandMsrpViolationBatchRun>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var dagId: String
        protected set

    @Column(nullable = false)
    lateinit var runId: String
        protected set

    @Column(nullable = false)
    lateinit var runAt: DateTime
        protected set

    @Column(nullable = false)
    lateinit var ingestedAt: DateTime
        protected set

    @Column(nullable = false)
    var issueCount: Int = 0
        protected set

    @Column(nullable = false)
    var createdCount: Int = 0
        protected set

    @Column(length = 32)
    @Enumerated(EnumType.STRING)
    lateinit var status: MsrpBatchRunStatus
        protected set

    @Column(length = 100)
    @Enumerated(EnumType.STRING)
    var readFailureReason: MsrpBatchReadFailureReason? = null
        protected set

    @Column
    @SerializeAsJson
    var skippedCountByReason: MsrpBatchSkipCounts? = null
        protected set

    @Column
    @SerializeAsJson
    var parseSkippedCountByReason: MsrpBatchSkipCounts? = null
        protected set

    @Column(length = 32)
    var cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>? = null
        protected set

    fun toRun(): MsrpViolationBatchRun = MsrpViolationBatchRun(
        runId = runId,
        runAt = runAt,
        ingestedAt = ingestedAt,
        issueCount = issueCount,
        createdCount = createdCount,
    )

    fun replaceRun(run: MsrpViolationBatchRun, outcome: MsrpBatchRunOutcome?) {
        runId = run.runId
        runAt = run.runAt
        ingestedAt = run.ingestedAt
        issueCount = run.issueCount
        createdCount = run.createdCount
        readFailureReason = (outcome as? MsrpBatchRunOutcome.ReadFailed)?.reason
        status = if (readFailureReason == null) MsrpBatchRunStatus.PROCESSED else MsrpBatchRunStatus.READ_FAILED
        val processed = outcome as? MsrpBatchRunOutcome.Processed
        skippedCountByReason = when (outcome) {
            MsrpBatchRunOutcome.Superseded -> MsrpBatchSkipCounts(mapOf("NotNewerThanLatestRun" to run.issueCount))
            is MsrpBatchRunOutcome.Processed -> MsrpBatchSkipCounts(outcome.skippedCountByReason)
            is MsrpBatchRunOutcome.ReadFailed, null -> null
        }
        parseSkippedCountByReason = processed?.parseSkippedCountByReason?.let(::MsrpBatchSkipCounts)
        cycleToken = processed?.cycleToken
    }

    internal constructor(
        brandToken: Token<BRAND>,
        dagId: String,
        run: MsrpViolationBatchRun,
        outcome: MsrpBatchRunOutcome?,
    ) : super() {
        this.id = Id.generate()
        this.brandToken = brandToken
        this.dagId = dagId
        replaceRun(run, outcome)
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            dagId: String,
            run: MsrpViolationBatchRun,
            outcome: MsrpBatchRunOutcome? = null,
        ): DbBrandMsrpViolationBatchRun {
            return session.save(
                DbBrandMsrpViolationBatchRun(
                    brandToken = brandToken,
                    dagId = dagId,
                    run = run,
                    outcome = outcome,
                ),
            )
        }
    }
}

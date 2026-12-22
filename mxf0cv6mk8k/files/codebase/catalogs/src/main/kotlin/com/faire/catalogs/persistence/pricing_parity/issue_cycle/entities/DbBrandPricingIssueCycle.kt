package com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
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

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Table(name = "brand_pricing_issue_cycles")
class DbBrandPricingIssueCycle :
    DbTimestampedEntity,
    DbExposedEntity<BRAND_PRICING_ISSUE_CYCLE> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBrandPricingIssueCycle>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    override lateinit var token: Token<BRAND_PRICING_ISSUE_CYCLE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 100)
    @Enumerated(EnumType.STRING)
    lateinit var program: PricingProgram
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var windowStart: DateTime
        protected set

    @Column
    var windowEnd: DateTime? = null

    @Column(length = 100)
    @Enumerated(EnumType.STRING)
    var closeReason: BrandPricingIssueCycleCloseReason? = null

    @Column
    var cooldownStartsAt: DateTime? = null

    @Column
    var actionDeadlineAt: DateTime? = null

    @Column(nullable = false)
    var countAsViolation: Boolean = false

    @Column(length = 32)
    var sourceAuditToken: String? = null

    @Column
    var firstIngestion: DateTime? = null

    @Column
    var lastIngestion: DateTime? = null

    @Column
    var firstCaptureAt: DateTime? = null

    @Column
    var lastCaptureAt: DateTime? = null

    @Column(nullable = false)
    lateinit var computedAt: DateTime

    @Column(nullable = false)
    @SerializeAsJson
    var metadata: BrandPricingIssueCycleMetadata = BrandPricingIssueCycleMetadata()

    fun updateFromBackfill(
        session: WriteSession,
        windowEnd: DateTime?,
        closeReason: BrandPricingIssueCycleCloseReason?,
        cooldownStartsAt: DateTime?,
        actionDeadlineAt: DateTime?,
        countAsViolation: Boolean,
        firstIngestion: DateTime?,
        lastIngestion: DateTime?,
        firstCaptureAt: DateTime?,
        lastCaptureAt: DateTime?,
        audit: Map<String, String>,
        cooldownBlockExpiresAt: DateTime?,
    ) {
        this.windowEnd = windowEnd
        this.closeReason = closeReason
        this.cooldownStartsAt = cooldownStartsAt
        this.actionDeadlineAt = actionDeadlineAt
        this.countAsViolation = countAsViolation
        this.firstIngestion = firstIngestion
        this.lastIngestion = lastIngestion
        this.firstCaptureAt = firstCaptureAt
        this.lastCaptureAt = lastCaptureAt
        this.metadata = metadata.copy(
            audit = audit,
            cooldownBlockExpiresAt = cooldownBlockExpiresAt ?: metadata.cooldownBlockExpiresAt,
        )
        session.update(this)
    }

    internal constructor(
        brandToken: Token<BRAND>,
        program: PricingProgram,
        windowStart: DateTime,
        computedAt: DateTime,
        sourceAuditToken: String?,
        firstIngestion: DateTime?,
        lastIngestion: DateTime?,
        firstCaptureAt: DateTime?,
        lastCaptureAt: DateTime?,
        windowEnd: DateTime?,
        closeReason: BrandPricingIssueCycleCloseReason?,
        cooldownStartsAt: DateTime?,
        actionDeadlineAt: DateTime?,
        countAsViolation: Boolean,
        metadata: BrandPricingIssueCycleMetadata,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>()
        this.brandToken = brandToken
        this.program = program
        this.windowStart = windowStart
        this.computedAt = computedAt
        this.sourceAuditToken = sourceAuditToken
        this.firstIngestion = firstIngestion
        this.lastIngestion = lastIngestion
        this.firstCaptureAt = firstCaptureAt
        this.lastCaptureAt = lastCaptureAt
        this.windowEnd = windowEnd
        this.closeReason = closeReason
        this.cooldownStartsAt = cooldownStartsAt
        this.actionDeadlineAt = actionDeadlineAt
        this.countAsViolation = countAsViolation
        this.metadata = metadata
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            program: PricingProgram,
            windowStart: DateTime,
            computedAt: DateTime,
            sourceAuditToken: String? = null,
            firstIngestion: DateTime? = null,
            lastIngestion: DateTime? = null,
            firstCaptureAt: DateTime? = null,
            lastCaptureAt: DateTime? = null,
            windowEnd: DateTime? = null,
            closeReason: BrandPricingIssueCycleCloseReason? = null,
            cooldownStartsAt: DateTime? = null,
            actionDeadlineAt: DateTime? = null,
            countAsViolation: Boolean = false,
            metadata: BrandPricingIssueCycleMetadata = BrandPricingIssueCycleMetadata(),
        ): DbBrandPricingIssueCycle {
            return session.save(
                DbBrandPricingIssueCycle(
                    brandToken = brandToken,
                    program = program,
                    windowStart = windowStart,
                    computedAt = computedAt,
                    sourceAuditToken = sourceAuditToken,
                    firstIngestion = firstIngestion,
                    lastIngestion = lastIngestion,
                    firstCaptureAt = firstCaptureAt,
                    lastCaptureAt = lastCaptureAt,
                    windowEnd = windowEnd,
                    closeReason = closeReason,
                    cooldownStartsAt = cooldownStartsAt,
                    actionDeadlineAt = actionDeadlineAt,
                    countAsViolation = countAsViolation,
                    metadata = metadata,
                ),
            )
        }
    }
}

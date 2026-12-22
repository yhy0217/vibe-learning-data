package com.faire.catalogs.false_oos.persistence.entities

import com.faire.catalogs.false_oos.persistence.entities.FalseOosExclusionReason
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Basic
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Persisted exclusion record for a (brand, product option) pair from the false OOS nudge.
 *
 * The row is created the first time a brand dismisses the false OOS nudge for a given product option;
 * subsequent dismissals append to [exclusionHistory] and bump [lastExcludedAt]. The tiered cadence
 * that drives those updates and the 1-year suppression window live in `FalseOosExclusionService`.
 */
@YawnEntity
@Entity
@Table(name = "false_oos_product_option_exclusion")
@IdClass(DbFalseOosProductOptionExclusion.PrimaryKey::class)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
class DbFalseOosProductOptionExclusion internal constructor() : DbEntity {
    /** Composite primary key: (brand_token, product_option_token). */
    @Embeddable
    data class PrimaryKey(
        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,
        @Column(name = "product_option_token", updatable = false, nullable = false)
        var productOptionToken: Token<PRODUCT_OPTION>,
    ) : SerializablePrimaryKey<DbFalseOosProductOptionExclusion>

    @Transient
    override val id: Id<DbFalseOosProductOptionExclusion> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "brand_token", updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    /** Hibernate optimistic-locking version. Bumped on every update so concurrent writers conflict. */
    @Column
    @Version
    var version: Long = 0

    /** When the brand first dismissed the false-OOS nudge for this product option. Set once on insert. */
    @Column(name = "first_excluded_at", nullable = false, updatable = false)
    lateinit var firstExcludedAt: DateTime
        protected set

    /** Soonest moment the banner is allowed to re-surface for this option. Refreshed on every dismissal. */
    @Column(name = "last_excluded_at", nullable = false)
    lateinit var lastExcludedAt: DateTime
        protected set

    /** Latest reason the brand selected when dismissing the nudge for this option. */
    @Column(name = "reason", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var reason: FalseOosExclusionReason
        protected set

    /** Free-form text accompanying [reason] when the brand picked an "other" / typed reason. */
    @Column(name = "reason_text", nullable = true)
    var reasonText: String? = null
        protected set

    /**
     * Full append-only history of exclusion events for this (brand, product option). Lazily loaded
     * because the banner read path does not need it.
     *
     * Wrapped in [ExclusionHistory] rather than exposed as a raw `List<...>` because
     * `@SerializeAsJson` collision detection is keyed on the erased Java type (`java.util.List`),
     * so two entities both using `@SerializeAsJson List<...>` would fail at startup.
     */
    @Basic(fetch = FetchType.LAZY)
    @Column(name = "exclusion_history", nullable = false)
    @SerializeAsJson
    var exclusionHistory: ExclusionHistory = ExclusionHistory()
        protected set

    /**
     * Append a new exclusion event to the history and refresh mutable fields ([reason],
     * [reasonText], [lastExcludedAt]). Does not touch [firstExcludedAt] (set once on insert).
     */
    fun appendExclusion(
        now: DateTime,
        reason: FalseOosExclusionReason,
        reasonText: String?,
        nextLastExcludedAt: DateTime,
    ) {
        this.exclusionHistory = ExclusionHistory(
            this.exclusionHistory.entries + ExclusionHistoryEntry(
                excludedAt = now,
                reason = reason,
                reasonText = reasonText,
            ),
        )
        this.reason = reason
        this.reasonText = reasonText
        this.lastExcludedAt = nextLastExcludedAt
    }

    /**
     * Wrapper around the persisted history list. See [exclusionHistory] for why we wrap.
     */
    data class ExclusionHistory(val entries: List<ExclusionHistoryEntry> = listOf())

    /**
     * One persisted exclusion event. Stored inside the [exclusionHistory] JSONB array.
     */
    data class ExclusionHistoryEntry(
        val excludedAt: DateTime,
        val reason: FalseOosExclusionReason,
        val reasonText: String?,
    )

    companion object {
        /**
         * Create a brand-new exclusion row for the very first dismissal. Sets [firstExcludedAt],
         * [lastExcludedAt], and seeds [exclusionHistory] with a single entry.
         */
        fun create(
            brandToken: Token<BRAND>,
            productOptionToken: Token<PRODUCT_OPTION>,
            now: DateTime,
            reason: FalseOosExclusionReason,
            reasonText: String?,
            lastExcludedAt: DateTime,
        ): DbFalseOosProductOptionExclusion {
            return DbFalseOosProductOptionExclusion().apply {
                this.brandToken = brandToken
                this.productOptionToken = productOptionToken
                this.firstExcludedAt = now
                this.lastExcludedAt = lastExcludedAt
                this.reason = reason
                this.reasonText = reasonText
                this.exclusionHistory = ExclusionHistory(
                    listOf(ExclusionHistoryEntry(excludedAt = now, reason = reason, reasonText = reasonText)),
                )
            }
        }
    }
}

package com.faire.catalogs.persistence.pricing_parity.downrank.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

/**
 * Authoritative per-signal product downrank state owned by catalogs. One row exists per active
 * `(productToken, downrankSignal)` pair; [firstFlaggedAt] is immutable once inserted.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Table(name = "pricing_downrank_product_signals")
class DbPricingDownrankProductSignal : DbTimestampedEntity {

    @javax.persistence.Id
    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbPricingDownrankProductSignal>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "downrank_signal", nullable = false, updatable = false, length = 100)
    lateinit var downrankSignalId: String
        protected set

    val downrankSignal: PricingDownrankSignal
        get() = PricingDownrankSignal(downrankSignalId)

    @Column(nullable = false)
    var score: Long = 0
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var firstFlaggedAt: DateTime
        protected set

    fun updateScoreAndBrand(
        score: Long,
        brandToken: Token<BRAND>,
    ): Boolean {
        PricingDownrankScores.validateActiveScore(downrankSignal, score)
        if (this.score == score && this.brandToken == brandToken) {
            return false
        }
        this.score = score
        this.brandToken = brandToken
        return true
    }

    internal constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        downrankSignal: PricingDownrankSignal,
        score: Long,
        firstFlaggedAt: DateTime,
    ) : super() {
        PricingDownrankScores.validateActiveScore(downrankSignal, score)
        this.id = Id.generate()
        this.productToken = productToken
        this.brandToken = brandToken
        this.downrankSignalId = downrankSignal.id
        this.score = score
        this.firstFlaggedAt = firstFlaggedAt
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            downrankSignal: PricingDownrankSignal,
            score: Long,
            firstFlaggedAt: DateTime,
        ): DbPricingDownrankProductSignal {
            return session.save(
                DbPricingDownrankProductSignal(
                    productToken = productToken,
                    brandToken = brandToken,
                    downrankSignal = downrankSignal,
                    score = score,
                    firstFlaggedAt = firstFlaggedAt,
                ),
            )
        }
    }
}

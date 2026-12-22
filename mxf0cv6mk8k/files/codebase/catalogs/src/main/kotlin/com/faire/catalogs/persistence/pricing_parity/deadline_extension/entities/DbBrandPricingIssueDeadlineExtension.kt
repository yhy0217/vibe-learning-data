package com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_DEADLINE_EXTENSION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Immutable
@Table(name = "brand_pricing_issue_deadline_extensions")
class DbBrandPricingIssueDeadlineExtension :
    DbTimestampedEntity,
    DbExposedEntity<BRAND_PRICING_ISSUE_DEADLINE_EXTENSION> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBrandPricingIssueDeadlineExtension>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    override lateinit var token: Token<BRAND_PRICING_ISSUE_DEADLINE_EXTENSION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>
        protected set

    @Column(nullable = false, updatable = false, length = 100)
    @Enumerated(EnumType.STRING)
    lateinit var program: PricingProgram
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var previousDeadlineAt: DateTime
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var newDeadlineAt: DateTime
        protected set

    @Column(nullable = false, updatable = false, length = 1000)
    lateinit var reason: String
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var grantedByUserToken: Token<USER>
        protected set

    internal constructor(
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        program: PricingProgram,
        previousDeadlineAt: DateTime,
        newDeadlineAt: DateTime,
        reason: String,
        grantedByUserToken: Token<USER>,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate<BRAND_PRICING_ISSUE_DEADLINE_EXTENSION>()
        this.brandToken = brandToken
        this.cycleToken = cycleToken
        this.program = program
        this.previousDeadlineAt = previousDeadlineAt
        this.newDeadlineAt = newDeadlineAt
        this.reason = reason
        this.grantedByUserToken = grantedByUserToken
    }

    object Factory {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
            program: PricingProgram,
            previousDeadlineAt: DateTime,
            newDeadlineAt: DateTime,
            reason: String,
            grantedByUserToken: Token<USER>,
        ): DbBrandPricingIssueDeadlineExtension {
            return session.save(
                DbBrandPricingIssueDeadlineExtension(
                    brandToken = brandToken,
                    cycleToken = cycleToken,
                    program = program,
                    previousDeadlineAt = previousDeadlineAt,
                    newDeadlineAt = newDeadlineAt,
                    reason = reason,
                    grantedByUserToken = grantedByUserToken,
                ),
            )
        }
    }
}

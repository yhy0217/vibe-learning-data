package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.Payment
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

internal object ExclusivityAgreementQueries :
    EntityWithTokenQueries<DbExclusivityAgreement, EXCLUSIVITY_AGREEMENT>(DbExclusivityAgreement::class.java) {
    private val COMPLETED_STATES = setOf(
        ExclusivityAgreement.State.CONCLUDED,
        ExclusivityAgreement.State.CANCELED,
        ExclusivityAgreement.State.REJECTED,
    )

    private val ACTIVE_STATES = setOf(
        ExclusivityAgreement.State.ACTIVE,
        ExclusivityAgreement.State.PENDING,
    )

    private val CANCELLED_STATES = setOf(
        ExclusivityAgreement.State.CANCELED,
        ExclusivityAgreement.State.REJECTED,
    )

    private val UNPAID_STATES = setOf(
        ExclusivityAgreement.State.PROCESSING_PAYMENTS,
        ExclusivityAgreement.State.RETAILER_PAYMENT_FAILED,
    )

    fun findActiveExclusivityAgreementsBrandTokensForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addIn(exclusivityAgreement.state, ACTIVE_STATES)
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            applyIfNotNull(brandTokens) {
                addIn(exclusivityAgreement.brandToken, it)
            }
            project(exclusivityAgreement.brandToken)
        }.set()
    }

    fun findActiveExclusivityAgreementsForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
    ): List<DbExclusivityAgreement> {
        return session.createYawnCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addIn(exclusivityAgreement.state, ACTIVE_STATES)
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            applyIfNotNull(brandTokens) {
                addIn(exclusivityAgreement.brandToken, it)
            }
        }.list()
    }

    fun findCancelledExclusivityAgreementBrandTokensAfter(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        startAt: DateTime,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addGt(exclusivityAgreement.startAt, startAt)
            addIn(exclusivityAgreement.state, CANCELLED_STATES)
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            addIn(exclusivityAgreement.brandToken, brandTokens)
            project(exclusivityAgreement.brandToken)
        }.set()
    }

    /**
     * Unpaid means the agreement has no retailer payment at all, or one that FAILED.
     */
    fun findUnpaidAgreementsByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        endAtFrom: DateTime,
    ): List<DbExclusivityAgreement> {
        return session.createYawnCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addIn(exclusivityAgreement.brandToken, brandTokens)
            addIn(
                exclusivityAgreement.state,
                listOf(
                    ExclusivityAgreement.State.PROCESSING_PAYMENTS,
                    ExclusivityAgreement.State.RETAILER_PAYMENT_FAILED,
                ),
            )
            addOr(
                YawnRestrictions.isNull(exclusivityAgreement.retailerPaymentState),
                YawnRestrictions.eq(exclusivityAgreement.retailerPaymentState, Payment.State.FAILED),
            )
            addGe(exclusivityAgreement.endAt, endAtFrom)
        }.list()
    }

    fun findUnsettledExclusivityAgreementBrandTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
        now: DateTime,
    ): Set<Token<BRAND>> {
        return unsettledExclusivityAgreementBaseCriteria(session, retailerToken, brandTokens, now)
            .applyProjection { exclusivityAgreement -> project(exclusivityAgreement.brandToken) }
            .set()
    }

    fun findUnsettledExclusivityAgreementsForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
        now: DateTime,
    ): List<DbExclusivityAgreement> {
        return unsettledExclusivityAgreementBaseCriteria(session, retailerToken, brandTokens, now).list()
    }

    fun hasActiveExclusivityAgreement(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return session.createYawnCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addIn(exclusivityAgreement.state, ACTIVE_STATES)
            addEq(exclusivityAgreement.retailerToken, retailerToken)
        }.exists()
    }

    /**
     * Deliberately applies no `endAt` bound, matching the monolith's existence check: a future-dated agreement is
     * unsettled. [findUnsettledExclusivityAgreementBrandTokens] takes a required `now` and does bound it.
     */
    fun hasUnsettledExclusivityAgreement(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return session.createYawnCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            addNotIn(exclusivityAgreement.state, COMPLETED_STATES)
            addOr(
                YawnRestrictions.isNull(exclusivityAgreement.retailerPaymentState),
                YawnRestrictions.ne(exclusivityAgreement.retailerPaymentState, Payment.State.COMPLETE),
            )
        }.exists()
    }

    fun hasExpiredUnpaidAgreement(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return session.createYawnCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            addIn(exclusivityAgreement.state, UNPAID_STATES)
            addOr(
                YawnRestrictions.isNull(exclusivityAgreement.retailerPaymentState),
                YawnRestrictions.eq(exclusivityAgreement.retailerPaymentState, Payment.State.FAILED),
            )
        }.exists()
    }

    private fun unsettledExclusivityAgreementBaseCriteria(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>?,
        now: DateTime,
    ): EntityYawnQueryBuilder<DbExclusivityAgreement, DbExclusivityAgreementTableDefType> {
        return session.createYawnCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            if (brandTokens != null) {
                addIn(exclusivityAgreement.brandToken, brandTokens)
            }
            addNotIn(exclusivityAgreement.state, COMPLETED_STATES)
            addLt(exclusivityAgreement.endAt, now)
            addOr(
                YawnRestrictions.isNull(exclusivityAgreement.retailerPaymentState),
                YawnRestrictions.ne(exclusivityAgreement.retailerPaymentState, Payment.State.COMPLETE),
            )
        }
    }
}

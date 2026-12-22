package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.ExclusivityAgreementRequest
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * The replica columns of an exclusivity agreement that the exclusivity graphs read, copied out of the session so they
 * can pass between producers. Stands in for the monolith's `ExclusivityAgreement` proto.
 */
internal data class ExclusivityAgreementSummary(
    val token: Token<EXCLUSIVITY_AGREEMENT>,
    val retailerToken: Token<RETAILER>?,
    val brandToken: Token<BRAND>,
    val state: ExclusivityAgreement.State,
    val startAt: DateTime,
    val endAt: DateTime,
    val concludedAt: DateTime?,
    val previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>?,
    val minimumSpendAmountCents: Long?,
    val minimumSpendCurrency: CurrencyUnit?,
) {
    constructor(agreement: DbExclusivityAgreement) : this(
        token = agreement.token,
        retailerToken = agreement.retailerToken,
        brandToken = agreement.brandToken,
        state = agreement.state,
        startAt = agreement.startAt,
        endAt = agreement.endAt,
        concludedAt = agreement.concludedAt,
        previousAgreementToken = agreement.previousAgreementToken,
        minimumSpendAmountCents = agreement.minimumSpendAmountCents,
        minimumSpendCurrency = agreement.minimumSpendCurrency,
    )
}

/**
 * The replica columns of an exclusivity agreement request that the exclusivity graphs read. Stands in for the
 * monolith's `ExclusivityAgreementRequest` proto.
 */
internal data class ExclusivityAgreementRequestSummary(
    val brandToken: Token<BRAND>,
    val state: ExclusivityAgreementRequest.State,
)

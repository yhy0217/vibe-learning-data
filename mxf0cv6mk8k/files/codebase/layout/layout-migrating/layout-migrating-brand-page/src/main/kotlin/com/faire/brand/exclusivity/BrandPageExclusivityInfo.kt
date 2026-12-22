package com.faire.brand.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState
import org.joda.time.DateTime

/**
 * What the brand page needs to know about the viewer's exclusivity relationship with the brand, as plain data.
 *
 * The enclosing graph produces this, and the card builder ([BrandPageExclusivityCardBuilder]) and header tag
 * producer ([com.faire.brand.header.BrandViewHeaderExclusivityTagProducer]) run over it. A null
 * [BrandPageExclusivityInfo] means the viewer sees no exclusivity at all: they have no retailer, or
 * [BrandPageExclusivityGate] switched the programme off for them. A producer must apply the gate before it looks
 * anything up.
 *
 * [state] is the RAW availability state rather than a pre-digested one, because the two consumers split it
 * differently. The header tag treats `PENDING` as a pending tag, while the promo card treats `PENDING` as an active
 * agreement and reports its balance and end date. Collapsing the state here would force one of them to change what it
 * shows.
 *
 * Every other field is nullable because it only exists in some states, and the consumers dereference it with `!!`
 * exactly where the states that need it do. A state that promises a field the source did not supply fails loudly
 * rather than rendering a half-built card.
 */
data class BrandPageExclusivityInfo(
    val state: ExclusivityAvailabilityState.State?,
    val agreementToken: Token<EXCLUSIVITY_AGREEMENT>?,
    val agreementEndAt: DateTime?,
    val agreementRequestState: ExclusivityAgreementRequest.State?,
    val retailerMinimumSpendProposal: FaireMoney?,
    val brandMinimumSpendCounterOffer: FaireMoney?,
    val commitmentRemaining: FaireMoney?,
)

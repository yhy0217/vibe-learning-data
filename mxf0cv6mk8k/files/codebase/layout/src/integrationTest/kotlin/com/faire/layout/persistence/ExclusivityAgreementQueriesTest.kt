package com.faire.layout.persistence

import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.Payment
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource

private val GEO_INDEX = FaireEncodedH3Index("8f2830828052d25")

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityAgreementQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `finds active and pending agreements for the retailer, filtered by brand`() {
        val retailerToken = Token.generate<RETAILER>()
        val activeBrandToken = Token.generate<BRAND>()
        val pendingBrandToken = Token.generate<BRAND>()
        val concludedBrandToken = Token.generate<BRAND>()
        val unrequestedBrandToken = Token.generate<BRAND>()

        seedAgreement(retailerToken, activeBrandToken, ExclusivityAgreement.State.ACTIVE)
        seedAgreement(retailerToken, pendingBrandToken, ExclusivityAgreement.State.PENDING)
        seedAgreement(retailerToken, concludedBrandToken, ExclusivityAgreement.State.CONCLUDED)
        seedAgreement(retailerToken, unrequestedBrandToken, ExclusivityAgreement.State.ACTIVE)

        val agreements = transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = setOf(activeBrandToken, pendingBrandToken, concludedBrandToken),
            ).associate { it.brandToken to it.state }
        }

        assertThat(agreements).containsOnlyKeys(activeBrandToken, pendingBrandToken)
        assertThat(agreements).containsEntry(activeBrandToken, ExclusivityAgreement.State.ACTIVE)
        assertThat(agreements).containsEntry(pendingBrandToken, ExclusivityAgreement.State.PENDING)
    }

    @Test
    fun `finds cancelled and rejected agreements that started after the cutoff`() {
        val retailerToken = Token.generate<RETAILER>()
        val cancelledBrandToken = Token.generate<BRAND>()
        val rejectedBrandToken = Token.generate<BRAND>()
        val activeBrandToken = Token.generate<BRAND>()

        seedAgreement(retailerToken, cancelledBrandToken, ExclusivityAgreement.State.CANCELED)
        seedAgreement(retailerToken, rejectedBrandToken, ExclusivityAgreement.State.REJECTED)
        seedAgreement(retailerToken, activeBrandToken, ExclusivityAgreement.State.ACTIVE)

        val brandTokens = findCancelledAfter(
            retailerToken = retailerToken,
            brandTokens = setOf(cancelledBrandToken, rejectedBrandToken, activeBrandToken),
            monthsAgo = 1,
        )

        assertThat(brandTokens).containsExactlyInAnyOrder(cancelledBrandToken, rejectedBrandToken)
    }

    @Test
    fun `excludes cancelled agreements that started before the cutoff`() {
        val retailerToken = Token.generate<RETAILER>()
        val cancelledBrandToken = Token.generate<BRAND>()

        seedAgreement(
            retailerToken = retailerToken,
            brandToken = cancelledBrandToken,
            state = ExclusivityAgreement.State.CANCELED,
            startAt = clock.currentDateTime().minusMonths(6),
        )

        val brandTokens = findCancelledAfter(
            retailerToken = retailerToken,
            brandTokens = setOf(cancelledBrandToken),
            monthsAgo = 1,
        )

        assertThat(brandTokens).isEmpty()
    }

    @Test
    fun `scopes cancelled agreements to the requested retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherRetailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()

        seedAgreement(otherRetailerToken, brandToken, ExclusivityAgreement.State.CANCELED)

        val brandTokens = findCancelledAfter(
            retailerToken = retailerToken,
            brandTokens = setOf(brandToken),
            monthsAgo = 1,
        )

        assertThat(brandTokens).isEmpty()
    }

    @ParameterizedTest
    @EnumSource(ExclusivityAgreement.State::class, names = ["ACTIVE", "PENDING"])
    fun `finds the active agreement for the pair in each active state`(state: ExclusivityAgreement.State) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val event = seedAgreementEvent(retailerToken, brandToken, state)

        val agreement = findActiveOrUnsettled(retailerToken, brandToken)

        assertThat(agreement).isNotNull()
        assertThat(agreement!!.token).isEqualTo(event.token)
        assertThat(agreement.endAt).isEqualTo(event.endAt)
        assertThat(agreement.state).isEqualTo(state)
    }

    @ParameterizedTest
    @EnumSource(ExclusivityAgreement.State::class, mode = EnumSource.Mode.EXCLUDE, names = ["ACTIVE", "PENDING"])
    fun `finds no agreement for a pair whose agreement has not ended and is not active`(
        state: ExclusivityAgreement.State,
    ) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        seedAgreementEvent(retailerToken, brandToken, state, endAt = clock.currentDateTime().plusDays(10))

        assertThat(findActiveOrUnsettled(retailerToken, brandToken)).isNull()
    }

    @ParameterizedTest
    @EnumSource(
        ExclusivityAgreement.State::class,
        mode = EnumSource.Mode.EXCLUDE,
        names = ["CONCLUDED", "CANCELED", "REJECTED", "ACTIVE", "PENDING"],
    )
    fun `finds the unsettled agreement for the pair in each state that is not completed`(
        state: ExclusivityAgreement.State,
    ) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val event = seedAgreementEvent(
            retailerToken,
            brandToken,
            state,
            endAt = clock.currentDateTime().minusDays(1),
        )

        val agreement = findActiveOrUnsettled(retailerToken, brandToken)

        assertThat(agreement).isNotNull()
        assertThat(agreement!!.token).isEqualTo(event.token)
    }

    @ParameterizedTest
    @EnumSource(ExclusivityAgreement.State::class, names = ["CONCLUDED", "CANCELED", "REJECTED"])
    fun `finds no unsettled agreement in a completed state`(state: ExclusivityAgreement.State) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        seedAgreementEvent(retailerToken, brandToken, state, endAt = clock.currentDateTime().minusDays(1))

        assertThat(findActiveOrUnsettled(retailerToken, brandToken)).isNull()
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(Payment.State::class, names = ["PENDING", "FAILED"])
    fun `an unsettled agreement needs a missing or incomplete retailer payment`(paymentState: Payment.State?) {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val event = seedAgreementEvent(
            retailerToken,
            brandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = clock.currentDateTime().minusDays(1),
            retailerPaymentState = paymentState,
        )

        assertThat(findActiveOrUnsettled(retailerToken, brandToken)?.token).isEqualTo(event.token)
    }

    @Test
    fun `finds no unsettled agreement once the retailer payment is complete`() {
        val retailerToken = Token.generate<RETAILER>()
        val settledBrandToken = Token.generate<BRAND>()
        seedAgreementEvent(
            retailerToken,
            settledBrandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = clock.currentDateTime().minusDays(1),
            retailerPaymentState = Payment.State.COMPLETE,
        )
        assertThat(findActiveOrUnsettled(retailerToken, settledBrandToken)).isNull()
    }

    @Test
    fun `an agreement is unsettled only strictly after it ends`() {
        val retailerToken = Token.generate<RETAILER>()
        val now = clock.currentDateTime()
        val endingNowBrandToken = Token.generate<BRAND>()
        val endedBrandToken = Token.generate<BRAND>()
        seedAgreementEvent(
            retailerToken,
            endingNowBrandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = now,
        )
        seedAgreementEvent(
            retailerToken,
            endedBrandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = now.minusSeconds(1),
        )

        assertThat(findActiveOrUnsettled(retailerToken, endingNowBrandToken, now)).isNull()
        assertThat(findActiveOrUnsettled(retailerToken, endedBrandToken, now)).isNotNull()
    }

    @Test
    fun `finds no agreement for a different retailer or a different brand`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        seedAgreementEvent(retailerToken, brandToken, ExclusivityAgreement.State.ACTIVE)
        val unsettledRetailerToken = Token.generate<RETAILER>()
        val unsettledBrandToken = Token.generate<BRAND>()
        seedAgreementEvent(
            unsettledRetailerToken,
            unsettledBrandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = clock.currentDateTime().minusDays(1),
        )

        assertThat(findActiveOrUnsettled(Token.generate(), brandToken)).isNull()
        assertThat(findActiveOrUnsettled(retailerToken, Token.generate())).isNull()
        assertThat(findActiveOrUnsettled(Token.generate(), unsettledBrandToken)).isNull()
        assertThat(findActiveOrUnsettled(unsettledRetailerToken, Token.generate())).isNull()
    }

    @Test
    fun `the agreement carries what the commitment spend needs`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val previousToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
        val concludedAt = clock.currentDateTime().minusHours(2)
        val event = seedAgreementEvent(
            retailerToken,
            brandToken,
            ExclusivityAgreement.State.ACTIVE,
            previousAgreementToken = previousToken,
            concludedAt = concludedAt,
        )

        val agreement = findActiveOrUnsettled(retailerToken, brandToken)!!

        assertThat(agreement.token).isEqualTo(event.token)
        assertThat(agreement.startAt).isEqualTo(event.startAt)
        assertThat(agreement.endAt).isEqualTo(event.endAt)
        assertThat(agreement.previousAgreementToken).isEqualTo(previousToken)
        assertThat(agreement.concludedAt).isEqualTo(concludedAt)
        assertThat(agreement.minimumSpendAmountCents).isEqualTo(event.minimumSpend.amountCents)
    }

    @Test
    fun `finds unsettled agreements for the retailer, filtered by brand`() {
        val retailerToken = Token.generate<RETAILER>()
        val unsettledBrandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val endedAt = clock.currentDateTime().minusDays(1)
        seedAgreementEvent(
            retailerToken,
            unsettledBrandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = endedAt,
        )
        seedAgreementEvent(
            retailerToken,
            otherBrandToken,
            ExclusivityAgreement.State.PROCESSING_PAYMENTS,
            endAt = endedAt,
        )

        val agreements = transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findUnsettledExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = setOf(unsettledBrandToken),
                now = clock.currentDateTime(),
            )
        }

        assertThat(agreements.map { it.brandToken }).containsExactly(unsettledBrandToken)
    }

    private fun findActiveOrUnsettled(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        now: DateTime = clock.currentDateTime(),
    ): FoundAgreement? {
        val brandTokens = setOf(brandToken)
        return transactor.callReplicaReadOnly { session ->
            val agreement = ExclusivityAgreementQueries.findActiveExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
            ).lastOrNull() ?: ExclusivityAgreementQueries.findUnsettledExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
                now = now,
            ).lastOrNull()
            agreement?.let { found ->
                FoundAgreement(
                    token = found.token,
                    state = found.state,
                    startAt = found.startAt,
                    endAt = found.endAt,
                    previousAgreementToken = found.previousAgreementToken,
                    concludedAt = found.concludedAt,
                    minimumSpendAmountCents = found.minimumSpendAmountCents,
                )
            }
        }
    }

    private data class FoundAgreement(
        val token: Token<EXCLUSIVITY_AGREEMENT>,
        val state: ExclusivityAgreement.State,
        val startAt: DateTime,
        val endAt: DateTime,
        val previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>?,
        val concludedAt: DateTime?,
        val minimumSpendAmountCents: Long?,
    )

    private fun seedAgreementEvent(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        endAt: DateTime = clock.currentDateTime().plusDays(30),
        retailerPaymentState: Payment.State? = null,
        previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null,
        concludedAt: DateTime? = null,
    ): ExclusivityAgreementEvent {
        return testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = endAt.minusDays(60),
            endAt = endAt,
            applicableGeoIndex = GEO_INDEX,
            retailerPaymentState = retailerPaymentState,
            previousAgreementToken = previousAgreementToken,
            concludedAt = concludedAt,
        )
    }

    private fun seedAgreement(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: ExclusivityAgreement.State,
        startAt: DateTime = clock.currentDateTime().minusDays(1),
    ) {
        testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            startAt = startAt,
            endAt = startAt.plusDays(30),
            applicableGeoIndex = GEO_INDEX,
        )
    }

    private fun findCancelledAfter(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
        monthsAgo: Int,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findCancelledExclusivityAgreementBrandTokensAfter(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
                startAt = clock.currentDateTime().minusMonths(monthsAgo),
            )
        }
    }
}
